package com.sweeten.order.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sweeten.common.paging.PageResult;
import com.sweeten.order.model.CheckoutRequest;
import com.sweeten.order.model.Order;
import com.sweeten.order.service.CheckoutService;
import com.sweeten.order.service.OrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(OrderController.class)
@DisplayName("订单控制器测试")
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private OrderService orderService;

    @MockBean
    private CheckoutService checkoutService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("员工新增订单 - 旧版自由格式请求体（客户端指定状态 / 金额 / 文本明细 / 订单号）→ 400，不会落库")
    void shouldRejectLegacyFreeFormOrderBody() throws Exception {
        String legacy = objectMapper.writeValueAsString(java.util.Map.of(
                "orderNo", "DS20990101000000000001", "customerName", "伪造", "phone", "13900000000",
                "items", "草莓慕斯 x100", "amount", 0.01, "status", 4, "address", "任意"));
        mockMvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(legacy))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(checkoutService);
    }

    @Test
    @DisplayName("员工新增订单 - 结算请求体交给 CheckoutService（服务端核价 + 扣库存），返回服务端生成的订单号")
    void shouldDelegateStaffOrderToCheckout() throws Exception {
        Order placed = new Order();
        placed.setId(7);
        placed.setOrderNo("DS20261101120000123456");
        placed.setAmount(76.0);
        when(checkoutService.placeOrder(any(CheckoutRequest.class))).thenReturn(placed);
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "customerName", "到店顾客", "phone", "13900000000", "address", "门店自提", "totalAmount", 76.0,
                "items", java.util.List.of(java.util.Map.of("productId", 1, "productName", "草莓慕斯", "price", 38.0, "qty", 2))));
        mockMvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.orderNo").value("DS20261101120000123456"))
                .andExpect(jsonPath("$.data.amount").value(76.0));
        verify(checkoutService).placeOrder(any(CheckoutRequest.class));
    }

    @Test
    @DisplayName("分页查询订单 - 返回成功")
    void shouldReturnPageResult() throws Exception {
        PageResult<Order> emptyPage = new PageResult<>();
        emptyPage.setTotal(0L);
        emptyPage.setRows(Collections.emptyList());
        when(orderService.page(any())).thenReturn(emptyPage);

        mockMvc.perform(get("/orders?page=1&pageSize=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1));
    }

    @Test
    @DisplayName("根据ID查询订单 - 存在时返回成功")
    void shouldGetById() throws Exception {
        Order order = new Order();
        order.setId(1);
        order.setOrderNo("DS20240601001");
        order.setCustomerName("测试用户");
        order.setItems("草莓慕斯 x1");
        order.setAmount(38.00);
        order.setStatus(1);

        when(orderService.getById(1)).thenReturn(order);

        mockMvc.perform(get("/orders/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.orderNo").value("DS20240601001"));
    }
}
