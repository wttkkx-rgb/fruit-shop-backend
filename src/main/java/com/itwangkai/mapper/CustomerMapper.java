package com.itwangkai.mapper;

import com.itwangkai.pojo.Customer;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface CustomerMapper {

    @Select("select * from customer where merchant_id = #{merchantId} order by update_time desc")
    List<Customer> list(String merchantId);

    /**
     * 分页查询客户，关键字与会员等级、状态条件全部下推到 SQL。
     *
     * <p>关键字匹配姓名 / 手机号 / 城市，与原来的内存实现保持一致；
     * 「偏好标签」的匹配改为用 EXISTS 子查询查 customer_tag，避免为了搜索
     * 标签而把全部客户读进内存。
     */
    List<Customer> listByFilter(@Param("merchantId") String merchantId,
                                @Param("keyword") String keyword,
                                @Param("memberLevel") String memberLevel,
                                @Param("status") String status,
                                @Param("orderBy") String orderBy);

    /** 与 {@link #listByFilter} 同条件的总数。 */
    long countByFilter(@Param("merchantId") String merchantId,
                       @Param("keyword") String keyword,
                       @Param("memberLevel") String memberLevel,
                       @Param("status") String status);

    /**
     * 客户页顶部统计：总数、VIP 数、复购数、累计消费。
     *
     * <p>复购口径为「下单次数 &gt;= 2」，下单次数来自 orders 聚合，
     * 因此这里用 LEFT JOIN 聚合子查询一次性算出来，替代原来先补齐
     * 每个客户的下单数据再在内存里统计的做法。
     */
    Map<String, Object> statisticsByFilter(@Param("merchantId") String merchantId,
                                           @Param("keyword") String keyword,
                                           @Param("memberLevel") String memberLevel,
                                           @Param("status") String status);

    @Select("select * from customer where id = #{id} and merchant_id = #{merchantId}")
    Customer getById(@Param("merchantId") String merchantId,
                     @Param("id") String id);

    /**
     * 按需更新客户资料。
     *
     * <p>memberLevel / status / remark 传 null 表示「保持原值」，SQL 用动态 set 拼装；
     * 返回受影响行数，供调用方校验是否真的写到了数据。
     */
    int updateProfile(@Param("merchantId") String merchantId,
                      @Param("id") String id,
                      @Param("memberLevel") String memberLevel,
                      @Param("status") String status,
                      @Param("remark") String remark,
                      @Param("updateTime") LocalDateTime updateTime);
}
