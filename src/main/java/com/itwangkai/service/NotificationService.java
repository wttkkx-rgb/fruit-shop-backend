package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.NotificationMapper;
import com.itwangkai.pojo.Notification;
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

    @Autowired
    private NotificationMapper notificationMapper;

    public Map<String, Object> list(Boolean read, Integer limit) {
        List<Notification> all = notificationMapper.list(MerchantContext.MERCHANT_ID);

        List<Notification> filtered = all.stream()
                .filter(notification -> read == null
                        || read.equals(Boolean.TRUE.equals(notification.getReadFlag())))
                .toList();

        filtered.forEach(notification -> {
            notification.setRead(Boolean.TRUE.equals(notification.getReadFlag()));
            notification.setTimeText(relativeTime(notification.getCreatedAt()));
        });

        long unreadCount = all.stream()
                .filter(notification -> !Boolean.TRUE.equals(notification.getReadFlag()))
                .count();

        int safeLimit = limit == null ? filtered.size() : Math.min(limit, filtered.size());
        List<Notification> items = filtered.subList(0, safeLimit);

        return Map.of("unreadCount", unreadCount, "items", items);
    }

    public Notification markRead(String id) {
        Notification existing = notificationMapper.getById(MerchantContext.MERCHANT_ID, id);

        if (existing == null) {
            throw new RuntimeException("通知不存在");
        }

        notificationMapper.markRead(MerchantContext.MERCHANT_ID, id, LocalDateTime.now());

        Notification updated = notificationMapper.getById(MerchantContext.MERCHANT_ID, id);
        updated.setRead(true);
        updated.setTimeText(relativeTime(updated.getCreatedAt()));

        return updated;
    }

    public Map<String, Object> markAllRead() {
        notificationMapper.markAllRead(MerchantContext.MERCHANT_ID, LocalDateTime.now());

        Map<String, Object> result = new HashMap<>();
        result.put("unreadCount", 0);

        return result;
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
