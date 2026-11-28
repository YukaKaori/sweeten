package com.sweeten.order.web;

import com.sweeten.audit.aspect.LogOperation;
import com.sweeten.common.paging.PageResult;
import com.sweeten.common.web.Result;
import com.sweeten.identity.security.RequirePermission;
import com.sweeten.order.model.CheckoutRequest;
import com.sweeten.order.model.Order;
import com.sweeten.order.model.OrderQueryParam;
import com.sweeten.order.service.CheckoutService;
import com.sweeten.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 工作台订单接口。
 * <p>
 * 服务端是价格、库存与订单状态的唯一依据（2026-11-01 M1 起）：
 * <ul>
 *   <li>新增订单（员工代客下单）与顾客商城结算走同一套逻辑（{@link CheckoutService}）：按商品库价格重算金额、
 *       原子扣减库存、服务端生成订单号、状态固定为待接单；不再接受客户端指定的金额、状态、订单号与自由文本明细；</li>
 *   <li>修改订单只能修改进行中订单的联系人、电话与地址；明细、金额、状态、订单号不可修改；</li>
 *   <li>状态只能经 PUT /orders/status 按 OrderStatus 流转（取消时回补库存、完成时发放积分）。</li>
 * </ul>
 */
@Slf4j
@RequestMapping("/orders")
@RestController
@Validated
@RequiredArgsConstructor
@Tag(name = "05-订单管理", description = "订单的增删改查与状态流转管理接口")
public class OrderController {

    private final OrderService orderService;
    private final CheckoutService checkoutService;

    @Operation(summary = "分页查询订单", description = "支持按订单号、客户名、状态、日期范围等条件分页查询订单列表")
    @RequirePermission("order:order:list")
    @GetMapping
    public Result page(@Valid OrderQueryParam queryParam) {
        log.info("分页查询订单:{}", queryParam);
        PageResult<Order> pageResult = orderService.page(queryParam);
        return Result.success(pageResult);
    }

    @Operation(summary = "根据ID查询订单详情", description = "根据订单ID查询订单的详细信息，含订单明细")
    @RequirePermission("order:order:list")
    @GetMapping("/{id}")
    public Result getById(@Parameter(description = "订单ID") @PathVariable Integer id) {
        log.info("根据id查询订单:{}", id);
        Order order = orderService.getById(id);
        return Result.success(order);
    }

    @Operation(summary = "新增订单（员工代客下单）",
            description = "请求体与顾客商城下单相同（商品 ID + 数量 + 客户端看到的总价）：服务端按商品库价格重算金额，"
                    + "与 totalAmount 不一致时拒单；库存在同一事务内原子扣减，任一商品失败整单回滚；订单号由服务端生成，状态为待接单")
    @RequirePermission("order:order:create")
    @LogOperation
    @PostMapping
    public Result save(@Valid @RequestBody CheckoutRequest request) {
        log.info("员工代客下单: {} 种商品, totalAmount={}", request.getItems().size(), request.getTotalAmount());
        Order order = checkoutService.placeOrder(request);
        return Result.success(Map.of("id", order.getId(), "orderNo", order.getOrderNo(), "amount", order.getAmount()));
    }

    @Operation(summary = "修改订单",
            description = "只能修改进行中订单的联系人、电话与地址；明细、金额、状态、订单号与当前值不一致时拒绝"
                    + "（状态请用 PUT /orders/status 流转）；已完成 / 已取消的订单不可修改")
    @RequirePermission("order:order:update")
    @LogOperation
    @PutMapping
    public Result update(@Valid @RequestBody Order order) {
        log.info("修改订单,id:{}", order.getId());
        orderService.update(order);
        return Result.success();
    }

    @Operation(summary = "订单状态流转", description = "按流转规则变更订单状态（待支付→待接单→制作中→配送中→已完成，待支付/待接单可取消）；取消时自动回补库存")
    @RequirePermission("order:order:update")
    @LogOperation
    @PutMapping("/status")
    public Result updateStatus(@Parameter(description = "订单ID") @RequestParam Integer id,
                               @Parameter(description = "目标状态 0-5") @RequestParam @Min(0) @Max(5) Integer status) {
        log.info("订单状态流转,id:{},status:{}", id, status);
        orderService.updateStatus(id, status);
        return Result.success();
    }

    @Operation(summary = "删除订单", description = "根据ID删除指定订单")
    @RequirePermission("order:order:delete")
    @LogOperation
    @DeleteMapping
    public Result delete(@Parameter(description = "订单ID") Integer id) {
        log.info("删除订单,id:{}", id);
        orderService.deleteById(id);
        return Result.success();
    }
}
