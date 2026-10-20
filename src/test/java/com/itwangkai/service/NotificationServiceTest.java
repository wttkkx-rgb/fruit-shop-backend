package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.NotificationMapper;
import com.itwangkai.pojo.Notification;
import com.itwangkai.pojo.Product;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 库存预警通知的触发条件。
 *
 * <p>背景：{@code notification} 表原来<b>只有读没有写</b> —— 25 行全是种子数据，
 * 运行期没有任何 insert 路径，顶栏铃铛永远是初始化那批历史数据。
 * 现在库存调整后由这里判断要不要提醒。
 *
 * <p>关键是<b>不能按「当前库存低」来发</b>：库存已经是 3 的商品，
 * 每调一次就写一条，铃铛会被同一商品刷屏。所以只在跨过阈值的那一次发。
 */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    private static final String MERCHANT_ID = "MERCHANT0001";

    private static final int THRESHOLD = 10;

    @Mock
    private NotificationMapper notificationMapper;

    @InjectMocks
    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        MerchantContext.set(MERCHANT_ID, "周运营", "USR0002");
    }

    @AfterEach
    void tearDown() {
        MerchantContext.clear();
    }

    private static Product product() {
        Product product = new Product();
        product.setId("PRD0001");
        product.setMerchantId(MERCHANT_ID);
        product.setName("红富士苹果");

        return product;
    }

    private Notification captured() {
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationMapper).insert(captor.capture());

        return captor.getValue();
    }

    @Test
    void notifiesWhenStockCrossesThreshold() {
        notificationService.notifyStockChanged(product(), THRESHOLD, THRESHOLD - 2);

        Notification notification = captured();
        assertEquals("stock", notification.getType());
        assertEquals("库存预警：红富士苹果", notification.getTitle());
        assertTrue(notification.getContent().contains("" + (THRESHOLD - 2)), notification.getContent());
        assertEquals("PRD0001", notification.getTargetId());
        assertEquals("/merchant/inventory/PRD0001/edit", notification.getTargetPath());
        assertEquals(MERCHANT_ID, notification.getMerchantId());
        assertEquals(Boolean.FALSE, notification.getReadFlag());
        assertTrue(notification.getId().startsWith("NTF"), notification.getId());
    }

    /** 已经在预警线下面继续减少，不再重复提醒。 */
    @Test
    void doesNotRepeatWhenAlreadyBelowThreshold() {
        notificationService.notifyStockChanged(product(), 5, 3);

        verify(notificationMapper, never()).insert(any());
    }

    /** 刚好压到 0 单独报「售罄」，哪怕之前就已经低于预警线。 */
    @Test
    void notifiesSoldOutEvenIfAlreadyLow() {
        notificationService.notifyStockChanged(product(), 3, 0);

        Notification notification = captured();
        assertEquals("商品已售罄：红富士苹果", notification.getTitle());
        assertTrue(notification.getContent().contains("补货"), notification.getContent());
    }

    @Test
    void doesNotNotifyWhenStockIncreases() {
        notificationService.notifyStockChanged(product(), 3, 20);

        verify(notificationMapper, never()).insert(any());
    }

    @Test
    void doesNotNotifyWhenStockStaysHigherThanThreshold() {
        notificationService.notifyStockChanged(product(), 30, 12);

        verify(notificationMapper, never()).insert(any());
    }

    /** 0 -> 0（对已经售罄的商品做一次 0 调整）不该再报一次售罄。 */
    @Test
    void doesNotNotifyWhenAlreadySoldOut() {
        notificationService.notifyStockChanged(product(), 0, 0);

        verify(notificationMapper, never()).insert(any());
    }
}
