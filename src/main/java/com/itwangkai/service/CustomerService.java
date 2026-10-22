package com.itwangkai.service;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.CustomerPreferenceMapper;
import com.itwangkai.mapper.CustomerTagMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.CustomerPreference;
import com.itwangkai.pojo.CustomerTag;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PageQuery;
import com.itwangkai.utils.SortSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class CustomerService {

    /** 对应 customer.member_level 的 enum 取值。 */
    private static final Set<String> MEMBER_LEVELS =
            Set.of("vip", "gold", "silver", "normal");

    /** 对应 customer.status 的 enum 取值。 */
    private static final Set<String> CUSTOMER_STATUSES = Set.of("active", "inactive");

    /**
     * 客户列表可排序字段：前端字段名 -> SQL 列表达式。
     *
     * <p>这两个值都不是 customer 表上的列，而是按 customer_id 聚合 orders 得来的。
     * 为了让「全量排序」生效，CustomerMapper.listByFilter 在带排序时会
     * left join 一个分组子查询（别名为 o），列表达式指向它的输出列。
     */
    private static final SortSpec SORT_SPEC = SortSpec.of(Map.of(
            "orderCount", "o.agg_order_count",
            "totalSpent", "o.agg_total_spent"));

    @Autowired
    private CustomerMapper customerMapper;

    @Autowired
    private CustomerTagMapper customerTagMapper;

    @Autowired
    private CustomerPreferenceMapper customerPreferenceMapper;

    @Autowired
    private OrderMapper orderMapper;

    /**
     * 客户分页。
     *
     * <p>筛选（含标签模糊匹配）与统计全部下推 SQL；当前页客户的下单聚合、
     * 标签、偏好用三次批量查询补齐，避免对每条客户单独回查。
     */
    public Map<String, Object> page(String keyword, String memberLevel,
                                    String status, int page, int pageSize,
                                    String sortField, String sortOrder) {
        String merchantId = MerchantContext.merchantId();
        String normalizedKeyword = PageQuery.normalizeKeyword(keyword);

        // 排序字段走白名单换算成列表达式；不传或写错时为 null，
        // XML 会回落到 update_time desc，与加排序功能之前完全一致。
        String orderBy = SORT_SPEC.resolve(sortField, sortOrder, "c.id");

        PageQuery query = PageQuery.of(page, pageSize);
        PageHelper.startPage(query.page(), query.pageSize());

        List<Customer> rows = customerMapper.listByFilter(
                merchantId, normalizedKeyword, memberLevel, status, orderBy);

        Page<Customer> paged = (Page<Customer>) rows;

        assemble(paged.getResult());

        Map<String, Object> aggregate = customerMapper.statisticsByFilter(
                merchantId, normalizedKeyword, memberLevel, status);

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalCustomerCount", longValue(aggregate, "totalCustomerCount"));
        statistics.put("vipCount", longValue(aggregate, "vipCount"));
        statistics.put("repeatCustomerCount", longValue(aggregate, "repeatCustomerCount"));
        statistics.put("totalSpent", decimalValue(aggregate, "totalSpent"));

        return Map.of(
                "statistics", statistics,
                "total", paged.getTotal(),
                "rows", paged.getResult());
    }

    public Customer detail(String id) {
        Customer customer = customerMapper.getById(MerchantContext.merchantId(), id);

        if (customer == null) {
            return null;
        }

        assemble(List.of(customer));

        return customer;
    }

    @Transactional
    public Customer updateProfile(String id, String memberLevel, String status,
                                  List<String> tags, List<String> preferredCategories,
                                  String remark) {
        Customer existing = customerMapper.getById(MerchantContext.merchantId(), id);

        if (existing == null) {
            throw new RuntimeException("客户不存在");
        }

        String safeLevel = blankToNull(memberLevel);
        String safeStatus = blankToNull(status);

        // 先挡在业务层，否则 'null' / 任意字符串会撞 enum 约束，
        // 落到 DataAccessException 变成一句「数据库操作失败」，看不出是哪个字段错了。
        if (safeLevel != null && !MEMBER_LEVELS.contains(safeLevel)) {
            throw new RuntimeException("会员等级不合法：" + safeLevel);
        }

        if (safeStatus != null && !CUSTOMER_STATUSES.contains(safeStatus)) {
            throw new RuntimeException("客户状态不合法：" + safeStatus);
        }

        int updated = customerMapper.updateProfile(
                MerchantContext.merchantId(), id, safeLevel, safeStatus,
                remark, LocalDateTime.now());

        if (updated == 0) {
            throw new RuntimeException("客户资料更新失败，请重试");
        }

        LocalDateTime now = LocalDateTime.now();

        // 标签与偏好是「全量替换」语义：null 表示本次不改，只有显式传了数组才替换。
        // 若无条件替换，一个只改会员等级的请求会把该客户的标签和偏好全部删光。
        if (tags != null) {
            replaceTags(id, tags, now);
        }

        if (preferredCategories != null) {
            replacePreferences(id, preferredCategories, now);
        }

        return detail(id);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private void replaceTags(String customerId, List<String> tags, LocalDateTime now) {
        customerTagMapper.deleteByCustomerId(MerchantContext.merchantId(), customerId);

        for (String tagName : normalizeList(tags, 10, 12)) {
            CustomerTag tag = new CustomerTag();
            tag.setId(IdUtils.next("CTG"));
            tag.setMerchantId(MerchantContext.merchantId());
            tag.setCustomerId(customerId);
            tag.setTagName(tagName);
            tag.setCreatedAt(now);
            customerTagMapper.insert(tag);
        }
    }

    private void replacePreferences(String customerId, List<String> preferredCategories,
                                    LocalDateTime now) {
        customerPreferenceMapper.deleteByCustomerId(MerchantContext.merchantId(), customerId);

        List<String> normalizedCategories = normalizeList(preferredCategories, 8, 50);
        int sortOrder = 1;

        for (String category : normalizedCategories) {
            CustomerPreference preference = new CustomerPreference();
            preference.setId(IdUtils.next("CPF"));
            preference.setMerchantId(MerchantContext.merchantId());
            preference.setCustomerId(customerId);
            preference.setCategory(category);
            preference.setSortOrder(sortOrder++);
            preference.setCreatedAt(now);
            customerPreferenceMapper.insert(preference);
        }
    }

    /**
     * 补齐当前页客户的下单聚合、标签与偏好。
     *
     * <p>下单聚合只查这批客户，不再对全商家订单做 group by 后在内存里筛。
     */
    private void assemble(List<Customer> customers) {
        if (customers.isEmpty()) {
            return;
        }

        String merchantId = MerchantContext.merchantId();

        List<String> customerIds = customers.stream()
                .map(Customer::getId)
                .toList();

        Map<String, Map<String, Object>> orderAggregate = orderMapper
                .aggregateByCustomerIds(merchantId, customerIds)
                .stream()
                .collect(Collectors.toMap(
                        row -> String.valueOf(row.get("customerId")),
                        row -> row,
                        (first, second) -> first));

        Map<String, List<String>> tagsByCustomer = customerTagMapper
                .listByCustomerIds(merchantId, customerIds)
                .stream()
                .collect(Collectors.groupingBy(
                        CustomerTag::getCustomerId,
                        Collectors.mapping(CustomerTag::getTagName, Collectors.toList())));

        Map<String, List<String>> preferencesByCustomer = customerPreferenceMapper
                .listByCustomerIds(merchantId, customerIds)
                .stream()
                .collect(Collectors.groupingBy(
                        CustomerPreference::getCustomerId,
                        Collectors.mapping(CustomerPreference::getCategory, Collectors.toList())));

        customers.forEach(customer -> {
            Map<String, Object> aggregate = orderAggregate.get(customer.getId());

            if (aggregate != null) {
                Object orderCount = aggregate.get("orderCount");
                Object totalSpent = aggregate.get("totalSpent");
                Object lastOrderAt = aggregate.get("lastOrderAt");

                customer.setOrderCount(orderCount == null
                        ? 0 : ((Number) orderCount).intValue());
                customer.setTotalSpent(totalSpent == null
                        ? BigDecimal.ZERO : new BigDecimal(totalSpent.toString()));

                if (lastOrderAt instanceof Timestamp timestamp) {
                    customer.setLastOrderAt(timestamp.toLocalDateTime());
                } else if (lastOrderAt instanceof LocalDateTime dateTime) {
                    customer.setLastOrderAt(dateTime);
                }
            } else {
                customer.setOrderCount(0);
                customer.setTotalSpent(BigDecimal.ZERO);
            }

            customer.setTags(tagsByCustomer.getOrDefault(customer.getId(), List.of()));
            customer.setPreferredCategories(
                    preferencesByCustomer.getOrDefault(customer.getId(), List.of()));
        });
    }

    private List<String> normalizeList(List<String> list, int maxCount, int maxLength) {
        if (list == null) {
            return List.of();
        }

        Set<String> result = new LinkedHashSet<>();

        for (String item : list) {
            String normalized = item == null ? "" : item.trim();

            if (!normalized.isEmpty() && normalized.length() <= maxLength) {
                result.add(normalized);
            }

            if (result.size() >= maxCount) {
                break;
            }
        }

        return List.copyOf(result);
    }

    private static long longValue(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);

        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static BigDecimal decimalValue(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);

        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }
}
