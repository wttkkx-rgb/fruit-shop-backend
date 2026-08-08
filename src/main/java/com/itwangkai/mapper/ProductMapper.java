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
