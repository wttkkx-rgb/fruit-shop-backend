package com.itwangkai.mapper;

import com.itwangkai.pojo.Product;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ProductMapper {

    @Select("select * from product where merchant_id = #{merchantId} and deleted = false order by update_time desc")
    List<Product> list(String merchantId);

    /**
     * 分页查询商品，筛选条件下推到 SQL。
     *
     * <p>库存状态口径必须和原内存实现保持一致：
     * normal 为库存 &gt;= 10，low 为 0 &lt; 库存 &lt; 10，out 为库存 = 0。
     * stock 为 NULL 时按 0 处理，因此归入 out。
     */
    @Select("""
            <script>
            select * from product
            where merchant_id = #{merchantId} and deleted = false
            <if test="keyword != null and keyword != ''">
                and name like concat('%', #{keyword}, '%')
            </if>
            <if test="status != null and status != ''">
                and status = #{status}
            </if>
            <if test="stockStatus == 'normal'">
                and coalesce(stock, 0) &gt;= 10
            </if>
            <if test="stockStatus == 'low'">
                and coalesce(stock, 0) &gt; 0 and coalesce(stock, 0) &lt; 10
            </if>
            <if test="stockStatus == 'out'">
                and coalesce(stock, 0) = 0
            </if>
            <if test="stockStatus == 'warning'">
                and coalesce(stock, 0) &lt; 10
            </if>
            order by update_time desc, id
            </script>
            """)
    List<Product> listByFilter(@Param("merchantId") String merchantId,
                               @Param("keyword") String keyword,
                               @Param("status") String status,
                               @Param("stockStatus") String stockStatus);

    /** 分页总数，与 {@link #listByFilter} 使用同一套条件。 */
    @Select("""
            <script>
            select count(*) from product
            where merchant_id = #{merchantId} and deleted = false
            <if test="keyword != null and keyword != ''">
                and name like concat('%', #{keyword}, '%')
            </if>
            <if test="status != null and status != ''">
                and status = #{status}
            </if>
            <if test="stockStatus == 'normal'">
                and coalesce(stock, 0) &gt;= 10
            </if>
            <if test="stockStatus == 'low'">
                and coalesce(stock, 0) &gt; 0 and coalesce(stock, 0) &lt; 10
            </if>
            <if test="stockStatus == 'out'">
                and coalesce(stock, 0) = 0
            </if>
            <if test="stockStatus == 'warning'">
                and coalesce(stock, 0) &lt; 10
            </if>
            </script>
            """)
    long countByFilter(@Param("merchantId") String merchantId,
                       @Param("keyword") String keyword,
                       @Param("status") String status,
                       @Param("stockStatus") String stockStatus);

    /**
     * 库存页顶部统计：商品总数 / 总库存 / 低库存数 / 售罄数。
     *
     * <p>这四个数字原本是对全量商品在内存里遍历得出的，改成一次聚合查询，
     * 避免为了几个计数把整张商品表读进 JVM。
     */
    @Select("""
            select
                count(*) as totalProducts,
                coalesce(sum(coalesce(stock, 0)), 0) as totalStock,
                coalesce(sum(case when coalesce(stock, 0) > 0 and coalesce(stock, 0) < 10 then 1 else 0 end), 0) as lowStockCount,
                coalesce(sum(case when coalesce(stock, 0) = 0 then 1 else 0 end), 0) as outOfStockCount
            from product
            where merchant_id = #{merchantId} and deleted = false
            """)
    java.util.Map<String, Object> inventoryStatistics(@Param("merchantId") String merchantId);

    @Select("select * from product where id = #{id} and merchant_id = #{merchantId} and deleted = false")
    Product getById(@Param("merchantId") String merchantId,
                    @Param("id") String id);

    @Insert("insert into product (id, merchant_id, sku, name, category, subtitle, image, price, " +
            "original_price, stock, origin, shipping_place, shelf_life, storage_method, " +
            "description, status, sales, deleted, created_at, update_time) " +
            "values (#{id}, #{merchantId}, #{sku}, #{name}, #{category}, #{subtitle}, #{image}, #{price}, " +
            "#{originalPrice}, #{stock}, #{origin}, #{shippingPlace}, #{shelfLife}, #{storageMethod}, " +
            "#{description}, #{status}, #{sales}, false, #{createdAt}, #{updateTime})")
    void insert(Product product);

    @Update("update product set name = #{name}, category = #{category}, subtitle = #{subtitle}, " +
            "image = #{image}, price = #{price}, original_price = #{originalPrice}, stock = #{stock}, " +
            "origin = #{origin}, shipping_place = #{shippingPlace}, " +
            "shelf_life = #{shelfLife}, storage_method = #{storageMethod}, description = #{description}, " +
            "status = #{status}, update_time = #{updateTime} " +
            "where id = #{id} and merchant_id = #{merchantId}")
    void update(Product product);

    @Update("update product set status = #{status}, update_time = #{updateTime} " +
            "where id = #{id} and merchant_id = #{merchantId}")
    void updateStatus(@Param("merchantId") String merchantId,
                      @Param("id") String id,
                      @Param("status") String status,
                      @Param("updateTime") LocalDateTime updateTime);

    @Delete("delete from product where id = #{id} and merchant_id = #{merchantId}")
    void deleteById(@Param("merchantId") String merchantId,
                    @Param("id") String id);

    @Update("update product set stock = #{stock}, update_time = #{updateTime} " +
            "where id = #{id} and merchant_id = #{merchantId}")
    void updateStock(@Param("merchantId") String merchantId,
                     @Param("id") String id,
                     @Param("stock") Integer stock,
                     @Param("updateTime") LocalDateTime updateTime);

    /**
     * 统计引用了该商品且尚未完成（未完成/待发货/已发货/售后中）的订单数
     */
    @Select("select count(*) from order_product op " +
            "join orders o on o.id = op.order_id " +
            "where op.merchant_id = #{merchantId} " +
            "and op.product_id = #{productId} " +
            "and o.merchant_id = #{merchantId} " +
            "and o.order_status not in ('completed', 'cancelled')")
    long countUnfinishedOrdersByProduct(
            @Param("merchantId") String merchantId,
            @Param("productId") String productId);
}
