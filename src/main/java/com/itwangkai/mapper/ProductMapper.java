package com.itwangkai.mapper;

import com.itwangkai.pojo.Product;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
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
    List<Product> listByFilter(@Param("merchantId") String merchantId,
                               @Param("keyword") String keyword,
                               @Param("status") String status,
                               @Param("stockStatus") String stockStatus,
                               @Param("orderBy") String orderBy);

    /** 分页总数，与 {@link #listByFilter} 使用同一套条件。 */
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
    java.util.Map<String, Object> inventoryStatistics(@Param("merchantId") String merchantId);

    @Select("select * from product where id = #{id} and merchant_id = #{merchantId} and deleted = false")
    Product getById(@Param("merchantId") String merchantId,
                    @Param("id") String id);

    void insert(Product product);

    /**
     * 部分更新：只有非 null 的字段会进入 SQL（XML 里用 {@code <set>} 动态拼）。
     *
     * <p>返回影响行数，供上层校验「确实改到了」——原先返回 void，改一行不存在的
     * 记录也会静默成功。
     */
    int update(Product product);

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
    long countUnfinishedOrdersByProduct(
            @Param("merchantId") String merchantId,
            @Param("productId") String productId);

    /**
     * 按主键加排他锁读取商品（SELECT ... FOR UPDATE）。
     *
     * <p>库存调整是「读库存 → 计算 → 写回」的三步，若用普通读，
     * 两个并发调整会读到同一个旧库存、各写回各的结果，后写覆盖先写——
     * 一笔加库存凭空消失。加行锁后，同一商品的调整在事务层面串行化。
     * 调用方必须处于事务内（adjustStock / AI 提案确认均已开启）。
     */
    @Select("select * from product where id = #{id} and merchant_id = #{merchantId} for update")
    Product lockById(@Param("merchantId") String merchantId, @Param("id") String id);

    /**
     * 只改价格的专用语句。
     *
     * <p>取代 {@link #update(Product)} 全列 UPDATE：全列更新会把读出来的
     * 旧值整行写回，与并发的库存调整互踩——改一次价格可能把别人刚改的
     * 库存悄悄还原。价格修改只允许触碰 price 与 update_time 两列。
     */
    @Update("update product set price = #{price}, update_time = #{updateTime} " +
            "where id = #{id} and merchant_id = #{merchantId}")
    int updatePrice(@Param("merchantId") String merchantId,
                    @Param("id") String id,
                    @Param("price") BigDecimal price,
                    @Param("updateTime") LocalDateTime updateTime);
}
