package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.NotificationMapper;
import com.itwangkai.pojo.Notification;
import com.itwangkai.pojo.Product;
import com.itwangkai.utils.IdUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class NotificationService {

    private static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 单次返回的最大通知条数，防止前端传超大 limit 变相全量拉取。 */
    private static final int MAX_LIMIT = 500;

    /**
     * 低库存预警线。
     *
     * <p>与 {@code ProductMapper.xml} 里 {@code stockStatus} 的判定保持一致
     * （{@code stock < 10} 算预警）。这个值目前是写死的，改的时候两边一起改。
     */
    private static final int LOW_STOCK_THRESHOLD = 10;

    @Autowired
    private NotificationMapper notificationMapper;

    /**
     * 通知列表。
     *
     * <p>原来取全量再在内存里 filter + subList，改成 SQL 的 read_flag 条件与 LIMIT，
     * 未读数走独立的 COUNT，不受列表筛选影响。
     */
    public Map<String, Object> list(Boolean read, Integer limit) {
        String merchantId = MerchantContext.merchantId();

        // limit 只限制返回条数，不参与分页语义；负数或 0 视为不限制
        Integer safeLimit = limit == null || limit <= 0 ? null : Math.min(limit, MAX_LIMIT);

        List<Notification> items = notificationMapper.listByFilter(
                merchantId, read, safeLimit);

        items.forEach(notification -> {
            notification.setRead(Boolean.TRUE.equals(notification.getReadFlag()));
            notification.setTimeText(relativeTime(notification.getCreatedAt()));
        });

        Map<String, Object> result = new HashMap<>();
        result.put("unreadCount", notificationMapper.countUnread(merchantId));
        result.put("total", notificationMapper.countByFilter(merchantId, read));
        result.put("items", items);

        return result;
    }

    public Notification markRead(String id) {
        Notification existing = notificationMapper.getById(MerchantContext.merchantId(), id);

        if (existing == null) {
            throw new RuntimeException("通知不存在");
        }

        notificationMapper.markRead(MerchantContext.merchantId(), id, LocalDateTime.now());

        Notification updated = notificationMapper.getById(MerchantContext.merchantId(), id);
        updated.setRead(true);
        updated.setTimeText(relativeTime(updated.getCreatedAt()));

        return updated;
    }

    public Map<String, Object> markAllRead() {
        notificationMapper.markAllRead(MerchantContext.merchantId(), LocalDateTime.now());

        Map<String, Object> result = new HashMap<>();
        result.put("unreadCount", 0);

        return result;
    }

    /**
     * 库存变动后写预警通知。
     *
     * <p>触发条件只看「这一次调整是否跨过阈值」，不是「当前库存低不低」：
     * 一个库存已经是 3 的商品，每调一次就写一条通知，铃铛会被同一个商品刷屏。
     *
     * <p>售罄（0）单独给一条，因为它的处置动作是「立刻补货/下架」，
     * 比「快没了」更紧急；两档只报一次，取更严重的那个。
     *
     * <p>由 {@code InventoryService.adjustStock} 在同一个事务里调用。
     */
    public void notifyStockChanged(Product product, int before, int after) {
        String title;
        String content;

        if (after == 0 && before > 0) {
            title = "商品已售罄：" + product.getName();
            content = "库存已归零，无法继续售卖，请尽快补货或先下架。";
        } else if (after < LOW_STOCK_THRESHOLD && before >= LOW_STOCK_THRESHOLD) {
            title = "库存预警：" + product.getName();
            content = "当前库存 " + after + "，低于预警线 " + LOW_STOCK_THRESHOLD + "，请及时补货。";
        } else {
            return;
        }

        Notification notification = new Notification();
        notification.setId(IdUtils.next("NTF"));
        notification.setMerchantId(MerchantContext.merchantId());
        notification.setTitle(title);
        notification.setContent(content);
        notification.setType("stock");
        notification.setTargetId(product.getId());
        notification.setTargetPath("/merchant/inventory/" + product.getId() + "/edit");
        notification.setReadFlag(false);
        notification.setCreatedAt(LocalDateTime.now());

        notificationMapper.insert(notification);
    }

    private String relativeTime(LocalDateTime time) {
        if (time == null) {
            return "";
        }

        long minutes = Duration.between(time, LocalDateTime.now()).toMinutes();

        if (minutes < 1) {
            return "刚刚";
        }

        if (minutes < 60) {
            return minutes + " 分钟前";
        }

        long hours = minutes / 60;

        if (hours < 24) {
            return hours + " 小时前";
        }

        long days = hours / 24;

        if (days < 7) {
            return days + " 天前";
        }

        return time.format(DATE_TIME_FORMATTER);
    }
}
