package com.sweeten.order.service;

import com.sweeten.common.exception.BusinessException;
import com.sweeten.order.mapper.OrderMapper;
import com.sweeten.order.model.Order;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("订单服务单元测试")
class OrderServiceTest {

    @Mock
    private OrderMapper orderMapper;

    @InjectMocks
    private OrderServiceImpl orderService;

    private Order testOrder;

    @BeforeEach
    void setUp() {
        testOrder = new Order();
        testOrder.setId(1);
        testOrder.setOrderNo("DS20240601001");
        testOrder.setCustomerName("测试用户");
        testOrder.setPhone("13800000001");
        testOrder.setItems("草莓慕斯 x1");
        testOrder.setAmount(38.00);
        testOrder.setStatus(1);
        testOrder.setAddress("北京市");
        testOrder.setCreateTime(LocalDateTime.now());
        testOrder.setUpdateTime(LocalDateTime.now());
    }

    @Test
    @DisplayName("根据ID查询订单 - 存在时应返回订单对象")
    void shouldGetById_WhenExists() {
        when(orderMapper.getById(1)).thenReturn(testOrder);
        Order result = orderService.getById(1);
        assertNotNull(result);
        assertEquals("DS20240601001", result.getOrderNo());
        verify(orderMapper).getById(1);
    }

    @Test
    @DisplayName("根据ID查询订单 - 不存在时应返回null")
    void shouldReturnNull_WhenNotExists() {
        when(orderMapper.getById(999)).thenReturn(null);
        Order result = orderService.getById(999);
        assertNull(result);
    }

    @Test
    @DisplayName("修改订单 - 只更新联系信息，且带原状态条件（与并发流转互斥）")
    void shouldUpdateOnlyContact_WithStatusCondition() {
        when(orderMapper.getById(1)).thenReturn(testOrder);
        when(orderMapper.updateContact(1, 1, null, null, "上海市")).thenReturn(1);
        Order toUpdate = new Order();
        toUpdate.setId(1);
        toUpdate.setAddress("上海市");
        orderService.update(toUpdate);
        verify(orderMapper).updateContact(1, 1, null, null, "上海市");
    }

    @Test
    @DisplayName("修改订单 - 读出整单原样提交（明细 / 金额 / 订单号未变）可以只改地址；金额不同写法视为同值")
    void shouldAcceptReadModifyWrite_WhenProtectedFieldsUnchanged() {
        when(orderMapper.getById(1)).thenReturn(testOrder);
        when(orderMapper.updateContact(anyInt(), any(), any(), any(), any())).thenReturn(1);
        Order toUpdate = copyOf(testOrder);
        toUpdate.setAmount(38.0);          // 38.00 与 38.0 同值
        toUpdate.setAddress("北京市海淀区");
        orderService.update(toUpdate);
        verify(orderMapper).updateContact(1, 1, "测试用户", "13800000001", "北京市海淀区");
    }

    @Test
    @DisplayName("修改订单 - 整单修改不能改状态（须走状态流转接口）")
    void shouldRejectStatusChange_WhenUpdating() {
        when(orderMapper.getById(1)).thenReturn(testOrder);
        Order toUpdate = new Order();
        toUpdate.setId(1);
        toUpdate.setStatus(4);
        assertThrows(BusinessException.class, () -> orderService.update(toUpdate));
        verify(orderMapper, never()).updateContact(anyInt(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("修改订单 - 明细不可修改（否则取消时会按改过的明细回补库存）")
    void shouldRejectItemsChange() {
        when(orderMapper.getById(1)).thenReturn(testOrder);
        Order toUpdate = copyOf(testOrder);
        toUpdate.setItems("[{\"productId\":1,\"productName\":\"草莓慕斯\",\"price\":38.0,\"qty\":99}]");
        BusinessException e = assertThrows(BusinessException.class, () -> orderService.update(toUpdate));
        assertTrue(e.getMessage().contains("明细"));
        verify(orderMapper, never()).updateContact(anyInt(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("修改订单 - 金额不可修改（完成时按金额发积分、营收按金额统计）")
    void shouldRejectAmountChange() {
        when(orderMapper.getById(1)).thenReturn(testOrder);
        Order toUpdate = copyOf(testOrder);
        toUpdate.setAmount(0.01);
        BusinessException e = assertThrows(BusinessException.class, () -> orderService.update(toUpdate));
        assertTrue(e.getMessage().contains("金额"));
        verify(orderMapper, never()).updateContact(anyInt(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("修改订单 - 订单号不可修改")
    void shouldRejectOrderNoChange() {
        when(orderMapper.getById(1)).thenReturn(testOrder);
        Order toUpdate = copyOf(testOrder);
        toUpdate.setOrderNo("DS20990101000000000000");
        assertThrows(BusinessException.class, () -> orderService.update(toUpdate));
        verify(orderMapper, never()).updateContact(anyInt(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("修改订单 - 已完成 / 已取消的订单不可修改")
    void shouldRejectUpdatingTerminalOrders() {
        for (int terminal : new int[]{4, 5}) {
            testOrder.setStatus(terminal);
            when(orderMapper.getById(1)).thenReturn(testOrder);
            Order toUpdate = new Order();
            toUpdate.setId(1);
            toUpdate.setAddress("上海市");
            assertThrows(BusinessException.class, () -> orderService.update(toUpdate), "status=" + terminal);
        }
        verify(orderMapper, never()).updateContact(anyInt(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("修改订单 - 读取后状态被并发流转改变（条件更新 0 行）→ 拒绝")
    void shouldRejectWhenStatusChangedConcurrently() {
        when(orderMapper.getById(1)).thenReturn(testOrder);
        when(orderMapper.updateContact(anyInt(), any(), any(), any(), any())).thenReturn(0);
        Order toUpdate = new Order();
        toUpdate.setId(1);
        toUpdate.setAddress("上海市");
        assertThrows(BusinessException.class, () -> orderService.update(toUpdate));
    }

    private static Order copyOf(Order source) {
        Order o = new Order();
        o.setId(source.getId());
        o.setOrderNo(source.getOrderNo());
        o.setCustomerName(source.getCustomerName());
        o.setPhone(source.getPhone());
        o.setItems(source.getItems());
        o.setAmount(source.getAmount());
        o.setStatus(source.getStatus());
        o.setAddress(source.getAddress());
        return o;
    }

    @Test
    @DisplayName("删除订单 - 已完成/已取消的订单可删除")
    void shouldCallDeleteById() {
        testOrder.setStatus(4);
        when(orderMapper.getById(1)).thenReturn(testOrder);
        orderService.deleteById(1);
        verify(orderMapper).deleteById(1);
    }

    @Test
    @DisplayName("删除订单 - 进行中的订单不能删除（须先取消以回补库存）")
    void shouldRejectDeletingActiveOrder() {
        when(orderMapper.getById(1)).thenReturn(testOrder); // status = 1 待接单
        assertThrows(BusinessException.class, () -> orderService.deleteById(1));
        verify(orderMapper, never()).deleteById(any());
    }
}
