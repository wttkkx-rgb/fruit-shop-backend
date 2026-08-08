package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.CustomerPreferenceMapper;
import com.itwangkai.mapper.CustomerTagMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.CustomerPreference;
import com.itwangkai.pojo.CustomerTag;
import com.itwangkai.utils.IdUtils;
import com.itwangkai.utils.PageUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class CustomerService {

    @Autowired
    private CustomerMapper customerMapper;

    @Autowired
    private CustomerTagMapper customerTagMapper;

    @Autowired
    private CustomerPreferenceMapper customerPreferenceMapper;

    @Autowired
    private OrderMapper orderMapper;

    public Map<String, Object> page(String keyword, String memberLevel,
                                    String status, int page, int pageSize) {
        List<Customer> all = customerMapper.list(MerchantContext.MERCHANT_ID);

        List<Customer> filtered = all.stream()
                .filter(customer -> matchesKeyword(customer, keyword))
                .filter(customer -> memberLevel == null || memberLevel.isBlank()
                        || memberLevel.equals(customer.getMemberLevel()))
                .filter(customer -> status == null || status.isBlank()
                        || status.equals(customer.getStatus()))
                .toList();

        assemble(filtered);

        List<Customer> rows = PageUtils.page(filtered, page, pageSize).getRows();

        BigDecimal totalSpent = filtered.stream()
                .map(customer -> customer.getTotalSpent() == null
                        ? BigDecimal.ZERO : customer.getTotalSpent())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<String, Object> statistics = new HashMap<>();
        statistics.put("totalCustomerCount", filtered.size());
        statistics.put("vipCount", filtered.stream()
                .filter(customer -> "vip".equals(customer.getMemberLevel()))
                .count());
        statistics.put("repeatCustomerCount", filtered.stream()
                .filter(customer -> (customer.getOrderCount() == null ? 0 : customer.getOrderCount()) >= 2)
                .count());
        statistics.put("totalSpent", totalSpent);

        return Map.of(
                "statistics", statistics,
                "total", (long) filtered.size(),
                "rows", rows);
    }

    public Customer detail(String id) {
        Customer customer = customerMapper.getById(MerchantContext.MERCHANT_ID, id);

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
        Customer existing = customerMapper.getById(MerchantContext.MERCHANT_ID, id);

        if (existing == null) {
            throw new RuntimeException("客户不存在");
        }

        customerMapper.updateProfile(
                MerchantContext.MERCHANT_ID, id, memberLevel, status,
                remark == null ? "" : remark, LocalDateTime.now());

        LocalDateTime now = LocalDateTime.now();

        customerTagMapper.deleteByCustomerId(MerchantContext.MERCHANT_ID, id);

        List<String> normalizedTags = normalizeList(tags, 10, 12);

        for (String tagName : normalizedTags) {
            CustomerTag tag = new CustomerTag();
            tag.setId(IdUtils.next("CTG"));
            tag.setMerchantId(MerchantContext.MERCHANT_ID);
            tag.setCustomerId(id);
            tag.setTagName(tagName);
            tag.setCreatedAt(now);
            customerTagMapper.insert(tag);
        }

        customerPreferenceMapper.deleteByCustomerId(MerchantContext.MERCHANT_ID, id);

        List<String> normalizedCategories = normalizeList(preferredCategories, 8, 50);
        int sortOrder = 1;

        for (String category : normalizedCategories) {
            CustomerPreference preference = new CustomerPreference();
            preference.setId(IdUtils.next("CPF"));
            preference.setMerchantId(MerchantContext.MERCHANT_ID);
            preference.setCustomerId(id);
            preference.setCategory(category);
            preference.setSortOrder(sortOrder++);
            preference.setCreatedAt(now);
            customerPreferenceMapper.insert(preference);
        }

        return detail(id);
    }

    private void assemble(List<Customer> customers) {
        if (customers.isEmpty()) {
            return;
        }

        List<String> customerIds = customers.stream()
                .map(Customer::getId)
                .toList();

        Map<String, Map<String, Object>> orderAggregate = orderMapper
                .aggregateByCustomer(MerchantContext.MERCHANT_ID)
                .stream()
                .collect(Collectors.toMap(
                        row -> String.valueOf(row.get("customerId")),
                        row -> row,
                        (first, second) -> first));

        Map<String, List<String>> tagsByCustomer = customerTagMapper
                .listByCustomerIds(MerchantContext.MERCHANT_ID, customerIds)
                .stream()
                .collect(Collectors.groupingBy(
                        CustomerTag::getCustomerId,
                        Collectors.mapping(CustomerTag::getTagName, Collectors.toList())));

        Map<String, List<String>> preferencesByCustomer = customerPreferenceMapper
                .listByCustomerIds(MerchantContext.MERCHANT_ID, customerIds)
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

    private boolean matchesKeyword(Customer customer, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return true;
        }

        String normalized = keyword.trim().toLowerCase(Locale.ROOT);

        String name = customer.getName() == null ? "" : customer.getName().toLowerCase(Locale.ROOT);
        String phone = customer.getPhone() == null ? "" : customer.getPhone().toLowerCase(Locale.ROOT);
        String city = customer.getCity() == null ? "" : customer.getCity().toLowerCase(Locale.ROOT);
        String tags = customer.getTags() == null ? "" : String.join(" ", customer.getTags()).toLowerCase(Locale.ROOT);

        return name.contains(normalized)
                || phone.contains(normalized)
                || city.contains(normalized)
                || tags.contains(normalized);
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
}
