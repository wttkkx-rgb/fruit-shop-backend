package com.itwangkai.controller;

import com.itwangkai.pojo.Result;
import com.itwangkai.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/merchant/notifications")
public class NotificationController {

    @Autowired
    private NotificationService notificationService;

    @GetMapping
    public Result list(@RequestParam(required = false) Boolean read,
                       @RequestParam(required = false) Integer limit) {
        return Result.success(notificationService.list(read, limit));
    }

    @PatchMapping("/{id}/read")
    public Result markRead(@PathVariable String id) {
        return Result.success(notificationService.markRead(id));
    }

    @PatchMapping("/read-all")
    public Result markAllRead() {
        return Result.success(notificationService.markAllRead());
    }
}
