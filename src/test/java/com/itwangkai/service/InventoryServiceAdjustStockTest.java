package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.StockRecordMapper;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.StockRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 库存调整的入参校验回归。
 *
 * <p>背景：{@code stock_record} 的 {@code reason} 是 {@code varchar(100) NOT NULL}、
 * {@code quantity} 是 {@code int unsigned}，而 {@code adjustStock} 原来是
 * 「拿到什么就写什么」：{@code quantity} 传 null 直接当 0（{@code set} 会把库存清空），
 * 原因缺失/超长、数量为负都要等 insert 撞数据库约束才报错，前端只看到一句
 * 「数据库操作失败」，看不出是哪个字段填错。
 *
 * <p>本类钉死的行为：<b>非法入参在写库之前就被挡下，且报错文案指向具体字段</b>；
 * 合法入参的库存计算与变动记录保持不变。
 */
@ExtendWith(MockitoExtension.class)
class InventoryServiceAdjustStockTest {

    private static final String MERCHANT_ID = "MERCHANT0001";

    private static final String PRODUCT_ID = "P0001";

    private static final String OPERATOR = "周运营";

    @Mock
    private ProductMapper productMapper;

    @Mock
    private StockRecordMapper stockRecordMapper;

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private InventoryService inventoryService;

    @BeforeEach
    void setUp() {
        MerchantContext.set(MERCHANT_ID, OPERATOR, "USR0002");

        // lenient：个别用例会把返回值改掉或压根不查商品（例如商品不存在），
        // 用严格模式会把这些「没被用到」的桩报成 UnnecessaryStubbing
        lenient().when(productMapper.lockById(MERCHANT_ID, PRODUCT_ID))
                .thenReturn(product(10, "红富士苹果"));
    }

    @AfterEach
    void tearDown() {
        MerchantContext.clear();
    }

    private static Product product(Integer stock, String name) {
        Product product = new Product();
        product.setId(PRODUCT_ID);
        product.setMerchantId(MERCHANT_ID);
        product.setName(name);
        product.setStock(stock);

        return product;
    }

    /** 捕获写入 stock_record 的那条记录。 */
    private StockRecord capturedRecord() {
        ArgumentCaptor<StockRecord> captor = ArgumentCaptor.forClass(StockRecord.class);
        verify(stockRecordMapper).insert(captor.capture());

        return captor.getValue();
    }

    /** 断言「库存没动、记录也没写」。 */
    private void assertNoWrite() {
        verify(productMapper, never()).updateStock(anyString(), anyString(), any(), any());
        verify(stockRecordMapper, never()).insert(any());
        verify(notificationService, never()).notifyStockChanged(any(), anyInt(), anyInt());
    }

    /** 库存改完要通知服务判断要不要发预警，参数是调整前后的库存。 */
    @Test
    void notifiesNotificationServiceWithBeforeAndAfter() {
        inventoryService.adjustStock(PRODUCT_ID, "increase", 5, "补货", OPERATOR);

        verify(notificationService).notifyStockChanged(any(), eq(10), eq(15));
    }

    @Test
    void increaseWritesExpectedStockAndRecord() {
        Map<String, Object> result = inventoryService.adjustStock(
                PRODUCT_ID, "increase", 5, "补货", OPERATOR);

        verify(productMapper).updateStock(eq(MERCHANT_ID), eq(PRODUCT_ID), eq(15), any());

        StockRecord record = capturedRecord();
        assertEquals("increase", record.getAdjustmentType());
        assertEquals("增加库存", record.getAdjustmentLabel());
        assertEquals(5, record.getQuantity().intValue());
        assertEquals(10, record.getBeforeStock().intValue());
        assertEquals(15, record.getAfterStock().intValue());
        assertEquals("补货", record.getReason());
        assertEquals(OPERATOR, record.getOperator());
        assertTrue(result.containsKey("record"));
    }

    @Test
    void decreaseWritesExpectedStock() {
        inventoryService.adjustStock(PRODUCT_ID, "decrease", 4, "损耗", OPERATOR);

        verify(productMapper).updateStock(eq(MERCHANT_ID), eq(PRODUCT_ID), eq(6), any());

        StockRecord record = capturedRecord();
        assertEquals("减少库存", record.getAdjustmentLabel());
        assertEquals(6, record.getAfterStock().intValue());
    }

    /** {@code set 0} 是合法操作（把库存清零），不能被「数量必须大于 0」误伤。 */
    @Test
    void setToZeroIsAllowed() {
        inventoryService.adjustStock(PRODUCT_ID, "set", 0, "盘点归零", OPERATOR);

        verify(productMapper).updateStock(eq(MERCHANT_ID), eq(PRODUCT_ID), eq(0), any());

        StockRecord record = capturedRecord();
        assertEquals("直接设置", record.getAdjustmentLabel());
        assertEquals(0, record.getAfterStock().intValue());
    }

    /** 原因缺失时曾经会把字符串 "null" 写进库，现在是入参错误。 */
    @Test
    void missingReasonIsRejectedBeforeWrite() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> inventoryService.adjustStock(PRODUCT_ID, "increase", 5, null, OPERATOR));

        assertEquals("调整原因不能为空", exception.getMessage());
        assertNoWrite();
    }

    @Test
    void blankReasonIsRejectedBeforeWrite() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> inventoryService.adjustStock(PRODUCT_ID, "increase", 5, "   ", OPERATOR));

        assertEquals("调整原因不能为空", exception.getMessage());
        assertNoWrite();
    }

    /** 业务层自己也要 trim，不能指望调用方替我们清空白。 */
    @Test
    void reasonIsTrimmedBeforeStore() {
        inventoryService.adjustStock(PRODUCT_ID, "increase", 1, "  补货 ", OPERATOR);

        assertEquals("补货", capturedRecord().getReason());
    }

    /** 列长 100，正好 100 个字符要放行，101 个才是错。 */
    @Test
    void reasonAtMaxLengthIsAccepted() {
        String hundred = "回".repeat(100);

        inventoryService.adjustStock(PRODUCT_ID, "increase", 1, hundred, OPERATOR);

        assertEquals(hundred, capturedRecord().getReason());
    }

    @Test
    void tooLongReasonIsRejectedBeforeWrite() {
        String tooLong = "回".repeat(101);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> inventoryService.adjustStock(PRODUCT_ID, "increase", 1, tooLong, OPERATOR));

        assertTrue(exception.getMessage().contains("100"), exception.getMessage());
        assertNoWrite();
    }

    /** 调整方式缺失以前会 NPE（switch 的 null），现在是可读的业务错误。 */
    @Test
    void missingAdjustmentTypeIsRejected() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> inventoryService.adjustStock(PRODUCT_ID, null, 5, "补货", OPERATOR));

        assertEquals("调整方式不能为空", exception.getMessage());
        assertNoWrite();
    }

    @Test
    void unknownAdjustmentTypeIsRejected() {
        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> inventoryService.adjustStock(PRODUCT_ID, "unknown", 5, "补货", OPERATOR));

        assertEquals("调整方式不合法", exception.getMessage());
        assertNoWrite();
    }

    /** quantity 缺失以前被当成 0，{@code set} 会把库存直接清零，属于静默改数据。 */
    @Test
    void missingQuantityIsRejected() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> inventoryService.adjustStock(PRODUCT_ID, "increase", null, "补货", OPERATOR));

        assertEquals("调整数量不能为空", exception.getMessage());
        assertNoWrite();
    }

    /** 负数的 {@code increase} 实际在减库存，label 与事实相反。 */
    @Test
    void negativeQuantityIsRejectedForIncrease() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> inventoryService.adjustStock(PRODUCT_ID, "increase", -3, "补货", OPERATOR));

        assertEquals("调整数量必须大于 0", exception.getMessage());
        assertNoWrite();
    }

    @Test
    void overdrawIsRejected() {
        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> inventoryService.adjustStock(PRODUCT_ID, "decrease", 11, "损耗", OPERATOR));

        assertEquals("调整后的库存不能小于 0", exception.getMessage());
        assertNoWrite();
    }

    @Test
    void missingProductIsRejected() {
        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> inventoryService.adjustStock("P9999", "increase", 1, "补货", OPERATOR));

        assertEquals("商品不存在", exception.getMessage());
        assertNoWrite();
    }

    /** 记录里的时间与库存更新时间取同一个 now，便于对账。 */
    @Test
    void recordAndUpdateShareTheSameTimestamp() {
        inventoryService.adjustStock(PRODUCT_ID, "increase", 2, "补货", OPERATOR);

        ArgumentCaptor<LocalDateTime> updateTime = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(productMapper).updateStock(anyString(), anyString(), any(), updateTime.capture());

        assertEquals(updateTime.getValue(), capturedRecord().getCreatedAt());
    }

    /** 库存为 null 视为 0，不因为一条脏数据就抛 NPE。 */
    @Test
    void nullStockIsTreatedAsZero() {
        lenient().when(productMapper.lockById(MERCHANT_ID, PRODUCT_ID))
                .thenReturn(product(null, "库存未初始化"));

        inventoryService.adjustStock(PRODUCT_ID, "increase", 3, "补货", OPERATOR);

        verify(productMapper).updateStock(eq(MERCHANT_ID), eq(PRODUCT_ID), eq(3), any());
        assertEquals(0, capturedRecord().getBeforeStock().intValue());
    }

    /** 操作人缺失时记录里就是空，不塞一个误导性的假名字（前置校验不拦这一项）。 */
    @Test
    void operatorIsStoredAsPassed() {
        inventoryService.adjustStock(PRODUCT_ID, "increase", 1, "补货", null);

        assertNull(capturedRecord().getOperator());
    }
}
