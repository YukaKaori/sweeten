package com.sweeten.order.service;

import com.sweeten.common.paging.PageResult;
import com.sweeten.order.model.Order;
import com.sweeten.order.model.OrderQueryParam;

public interface OrderService {

    //分页查询订单
    PageResult<Order> page(OrderQueryParam queryParam);

    //根据ID查询订单详情
    Order getById(Integer id);

    //顾客查单：订单号与下单手机号同时匹配才返回，否则返回 null
    Order findByOrderNoAndPhone(String orderNo, String phone);

    // 新增订单只有一条路径：CheckoutService.placeOrder（顾客商城结算与员工代客下单共用，服务端核价 + 原子扣库存）。
    // 原先直接插入任意金额 / 状态 / 明细的 save(Order) 已于 2026-11-01（M1）移除。

    //修改订单：只能修改进行中订单的联系人、电话与地址；明细、金额、状态、订单号不可修改
    void update(Order order);

    //订单状态流转（按 OrderStatus 校验流转规则；取消时回补库存；发布 OrderStatusChangedEvent）
    void updateStatus(Integer id, Integer status);

    //删除订单
    void deleteById(Integer id);
}
