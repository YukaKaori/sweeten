package com.sweeten.order;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sweeten.common.exception.BusinessException;
import com.sweeten.identity.security.JwtUtils;
import com.sweeten.order.model.CheckoutRequest;
import com.sweeten.order.model.OrderLine;
import com.sweeten.order.service.CheckoutService;
import com.sweeten.order.service.OrderService;
import com.sweeten.support.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 订单与库存完整性（M1）：员工订单接口不能绕过服务端规则，取消不会凭空生成库存，并发下库存一致，
 * 甜品编辑不会用旧库存覆盖期间的扣减。走真实 Controller + Service + MyBatis + H2。
 * <p>
 * 种子（data.sql）：1 草莓慕斯 38.00；2 提拉米苏 32.00；3 抹茶拿铁 28.00；4 红丝绒蛋糕 已下架。
 */
@AutoConfigureMockMvc
// LOCK_TIMEOUT：并发用例里等待行锁的事务不应因 H2 默认 1 秒超时而误报失败
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:orderintegrity;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;NON_KEYWORDS=BEGIN,END;LOCK_TIMEOUT=10000")
@DisplayName("订单与库存完整性")
class OrderIntegrityIntegrationTest extends BaseTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtUtils jwtUtils;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CheckoutService checkoutService;
    @Autowired
    private OrderService orderService;

    @BeforeEach
    void resetDesserts() {
        jdbc.update("update dessert set price = 38.00, stock = 50, sales = 100, status = 1 where id = 1");
        jdbc.update("update dessert set price = 32.00, stock = 30, sales = 80, status = 1 where id = 2");
        jdbc.update("update dessert set price = 28.00, stock = 100, sales = 200, status = 1 where id = 3");
    }

    private String admin() {
        return jwtUtils.generateJwt(Map.of("id", 1, "username", "admin", "roles", List.of("super_admin")));
    }

    private int stockOf(int id) {
        return jdbc.queryForObject("select stock from dessert where id = ?", Integer.class, id);
    }

    private int orderCount() {
        return jdbc.queryForObject("select count(*) from orders", Integer.class);
    }

    private String checkoutBody(String phone, double total, Object... idQtyPairs) throws Exception {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < idQtyPairs.length; i += 2) {
            items.add(Map.of("productId", idQtyPairs[i], "productName", "客户端名称", "price", 0.01, "qty", idQtyPairs[i + 1]));
        }
        return objectMapper.writeValueAsString(Map.of(
                "customerName", "代客下单", "phone", phone, "address", "门店自提", "totalAmount", total, "items", items));
    }

    /** 员工代客下单，返回订单 ID */
    private int staffOrder(String phone, double total, Object... idQtyPairs) throws Exception {
        MvcResult result = mockMvc.perform(post("/orders").header("token", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(checkoutBody(phone, total, idQtyPairs)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
        assertTrue(data.get("orderNo").asText().matches("^DS\\d{18}$"), data.toString());
        return data.get("id").asInt();
    }

    private Map<String, Object> orderRow(int id) {
        return jdbc.queryForMap("select order_no, customer_name, phone, items, amount, status, address from orders where id = ?", id);
    }

    private void transition(int id, int status) throws Exception {
        mockMvc.perform(put("/orders/status").header("token", admin()).param("id", String.valueOf(id)).param("status", String.valueOf(status)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1));
    }

    private String putBody(int id, Map<String, Object> overrides) throws Exception {
        Map<String, Object> row = orderRow(id);
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("orderNo", row.get("order_no"));
        body.put("customerName", row.get("customer_name"));
        body.put("phone", row.get("phone"));
        body.put("items", row.get("items"));
        body.put("amount", ((Number) row.get("amount")).doubleValue());
        body.put("status", ((Number) row.get("status")).intValue());
        body.put("address", row.get("address"));
        body.putAll(overrides);
        return objectMapper.writeValueAsString(body);
    }

    // ==================== 新增订单 ====================

    @Test
    @DisplayName("员工新增订单：旧版自由格式（自定状态 / 金额 / 文本明细 / 订单号）→ 400，不落单、不动库存")
    void fabricatedStaffOrderIsRejected() throws Exception {
        int before = orderCount();
        String fabricated = objectMapper.writeValueAsString(Map.of(
                "orderNo", "DS20990101000000000001", "customerName", "伪造", "phone", "13900000000",
                "items", "[{\"productId\":1,\"qty\":40}]", "amount", 0.01, "status", 4, "address", "任意"));
        mockMvc.perform(post("/orders").header("token", admin()).contentType(MediaType.APPLICATION_JSON).content(fabricated))
                .andExpect(status().isBadRequest());
        assertEquals(before, orderCount());
        assertEquals(50, stockOf(1));
    }

    @Test
    @DisplayName("员工新增订单：客户端单价 / 总价被篡改 → 400，库存不变")
    void staffOrderWithTamperedTotalIsRejected() throws Exception {
        mockMvc.perform(post("/orders").header("token", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(checkoutBody("13900001111", 0.02, 1, 2)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg", containsString("价格已更新")));
        assertEquals(50, stockOf(1));
    }

    @Test
    @DisplayName("员工新增订单：按库内价格核算、原子扣库存、状态为待接单、订单号由服务端生成")
    void staffOrderUsesServerRules() throws Exception {
        int id = staffOrder("13900001112", 76.00, 1, 2);
        Map<String, Object> row = orderRow(id);
        assertEquals(1, ((Number) row.get("status")).intValue());
        assertEquals(0, new java.math.BigDecimal("76.00").compareTo((java.math.BigDecimal) row.get("amount")));
        assertTrue(((String) row.get("items")).contains("\"productName\":\"草莓慕斯\""));
        assertEquals(48, stockOf(1));
    }

    @Test
    @DisplayName("员工新增订单：任一商品库存不足 → 整单回滚，已扣的其它商品库存恢复")
    void failedStaffOrderLeavesNoPartialDeduction() throws Exception {
        int before = orderCount();
        mockMvc.perform(post("/orders").header("token", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(checkoutBody("13900001113", 38.0 + 32.0 * 31, 1, 1, 2, 31)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg", containsString("库存不足")));
        assertEquals(50, stockOf(1));
        assertEquals(30, stockOf(2));
        assertEquals(before, orderCount());
    }

    @Test
    @DisplayName("员工新增订单：不存在商品、下架商品或超大数量（含多行累加超限）均被拒，库存不变")
    void invalidCatalogItemsAndOverflowQuantitiesAreRejected() throws Exception {
        int before = orderCount();
        // 不存在的商品 ID
        mockMvc.perform(post("/orders").header("token", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(checkoutBody("13900001121", 38.0, 99999, 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg", containsString("商品不存在")));
        // 已下架商品（id=4 红丝绒蛋糕 status=0）
        mockMvc.perform(post("/orders").header("token", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(checkoutBody("13900001121", 108.0, 4, 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg", containsString("已下架")));
        // 超大数量与多行合并超限（防整数溢出为负数导致反向加库存）
        mockMvc.perform(post("/orders").header("token", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutBody("13900001121", 38.0 * 12000, 1, 6000, 1, 6000)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/orders").header("token", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkoutBody("13900001121", 38.0, 1, 2_000_000_000, 1, 2_000_000_000)))
                .andExpect(status().isBadRequest());

        assertEquals(50, stockOf(1));
        assertEquals(before, orderCount());
    }

    @Test
    @DisplayName("越权防护：仅有订单只读权限的财务角色不能新增、修改或流转订单状态（403）")
    void readOnlyFinanceRoleCannotMutateOrders() throws Exception {
        // 种子中 role 5=finance；绑定订单只读权限并创建一个财务账号测试权限边界
        if (jdbc.queryForObject("select count(*) from sys_role_permission where role_id = 5 and permission_id = 1", Integer.class) == 0) {
            jdbc.update("insert into sys_role_permission (role_id, permission_id) values (5, 1)");
        }
        if (jdbc.queryForObject("select count(*) from emp where id = 15", Integer.class) == 0) {
            jdbc.update("insert into emp (id, username, password, name, gender, job) values (15, 'fin01', "
                    + "'$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iAt6Z5Eh', '财务', 2, 5)");
            jdbc.update("insert into sys_user_role (user_id, role_id) values (15, 5)");
        }
        String financeToken = jwtUtils.generateJwt(Map.of("id", 15, "username", "fin01", "roles", List.of("finance")));
        int id = staffOrder("13900001122", 28.00, 3, 1);

        mockMvc.perform(post("/orders").header("token", financeToken)
                        .contentType(MediaType.APPLICATION_JSON).content(checkoutBody("13900001123", 28.00, 3, 1)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/orders").header("token", financeToken)
                        .contentType(MediaType.APPLICATION_JSON).content(putBody(id, Map.of("address", "篡改地址"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/orders/status").header("token", financeToken)
                        .param("id", String.valueOf(id)).param("status", "5"))
                .andExpect(status().isForbidden());
        assertEquals(1, ((Number) orderRow(id).get("status")).intValue());
    }

    // ==================== 修改订单 ====================

    @Test
    @DisplayName("修改订单：改大明细被拒；随后取消只回补下单时实际扣减的数量（不会凭空生成库存）")
    void enlargedItemsCannotInflateRestoredStock() throws Exception {
        int id = staffOrder("13900001114", 76.00, 1, 2);
        assertEquals(48, stockOf(1));
        String inflated = "[{\"productId\":1,\"productName\":\"草莓慕斯\",\"price\":38.0,\"qty\":40}]";
        mockMvc.perform(put("/orders").header("token", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(putBody(id, Map.of("items", inflated))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg", containsString("明细")));

        transition(id, 5);
        assertEquals(50, stockOf(1), "取消只应回补 2 件");
    }

    @Test
    @DisplayName("修改订单：改金额被拒；订单完成后按下单金额发放积分（无法借改金额刷积分）")
    void amountCannotBeChangedToInflatePoints() throws Exception {
        String phone = "13900001115";
        int id = staffOrder(phone, 56.00, 3, 2);
        mockMvc.perform(put("/orders").header("token", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(putBody(id, Map.of("amount", 9999.0))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg", containsString("金额")));

        transition(id, 2);
        transition(id, 3);
        transition(id, 4);
        assertEquals(56, jdbc.queryForObject("select points from member where phone = ?", Integer.class, phone));
    }

    @Test
    @DisplayName("修改订单：进行中订单可以改联系人 / 电话 / 地址，明细、金额、状态保持不变；已完成订单不可改")
    void contactCanBeCorrectedOnlyWhileActive() throws Exception {
        int id = staffOrder("13900001116", 28.00, 3, 1);
        Map<String, Object> before = orderRow(id);
        mockMvc.perform(put("/orders").header("token", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(putBody(id, Map.of("address", "上海市徐汇区 1 号", "customerName", "改正的姓名"))))
                .andExpect(status().isOk());
        Map<String, Object> after = orderRow(id);
        assertEquals("上海市徐汇区 1 号", after.get("address"));
        assertEquals("改正的姓名", after.get("customer_name"));
        assertEquals(before.get("items"), after.get("items"));
        assertEquals(before.get("amount"), after.get("amount"));
        assertEquals(before.get("status"), after.get("status"));

        transition(id, 2);
        transition(id, 3);
        transition(id, 4);
        mockMvc.perform(put("/orders").header("token", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(putBody(id, Map.of("address", "北京市"))))
                .andExpect(status().isBadRequest());
    }

    // ==================== 状态流转 ====================

    @Test
    @DisplayName("状态流转：重复取消是幂等的（只回补一次）；非法跳转与已完成后取消被拒")
    void duplicateAndInvalidTransitionsAreSafe() throws Exception {
        int id = staffOrder("13900001117", 64.00, 2, 2);
        assertEquals(28, stockOf(2));
        transition(id, 5);
        transition(id, 5);
        assertEquals(30, stockOf(2), "重复取消不得重复回补");

        int other = staffOrder("13900001118", 28.00, 3, 1);
        mockMvc.perform(put("/orders/status").header("token", admin()).param("id", String.valueOf(other)).param("status", "4"))
                .andExpect(status().isBadRequest());
        transition(other, 2);
        transition(other, 3);
        transition(other, 4);
        mockMvc.perform(put("/orders/status").header("token", admin()).param("id", String.valueOf(other)).param("status", "5"))
                .andExpect(status().isBadRequest());
        assertEquals(99, stockOf(3), "已完成订单不能取消，库存不回补");
    }

    @Test
    @DisplayName("并发：同一订单被多人同时取消，库存只回补一次")
    void concurrentCancellationRestoresStockOnce() throws Exception {
        int id = staffOrder("13900001119", 96.00, 2, 3);
        assertEquals(27, stockOf(2));
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tasks.add(() -> {
                try {
                    orderService.updateStatus(id, 5);
                    return true;
                } catch (BusinessException e) {
                    return false; // "订单状态已被他人更新"
                }
            });
        }
        runConcurrently(tasks);
        assertEquals(30, stockOf(2));
        assertEquals(5, ((Number) orderRow(id).get("status")).intValue());
    }

    @Test
    @DisplayName("并发：多人抢购最后 3 件，只成交 3 单，库存不为负，失败的下单不落单")
    void concurrentCheckoutNeverOversells() throws Exception {
        jdbc.update("update dessert set stock = 3 where id = 2");
        int before = orderCount();
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String phone = "1390000" + String.format("%04d", 2000 + i);
            tasks.add(() -> {
                CheckoutRequest request = new CheckoutRequest();
                request.setCustomerName("抢购");
                request.setPhone(phone);
                request.setAddress("测试路");
                request.setTotalAmount(32.0);
                OrderLine line = new OrderLine();
                line.setProductId(2);
                line.setProductName("提拉米苏");
                line.setPrice(32.0);
                line.setQty(1);
                request.setItems(List.of(line));
                try {
                    checkoutService.placeOrder(request);
                    return true;
                } catch (BusinessException e) {
                    return false; // 库存不足
                }
            });
        }
        List<Boolean> results = runConcurrently(tasks);
        assertEquals(3, results.stream().filter(Boolean::booleanValue).count());
        assertEquals(0, stockOf(2));
        assertEquals(before + 3, orderCount());
    }

    private static List<Boolean> runConcurrently(List<Callable<Boolean>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (Callable<Boolean> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Boolean> results = new ArrayList<>();
            for (Future<Boolean> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    // ==================== 甜品库存编辑 ====================

    @Test
    @DisplayName("甜品编辑：表单打开后有人下单，带旧库存保存被拒；不改库存的保存不会覆盖期间的扣减")
    void dessertEditDoesNotOverwriteConcurrentDeductions() throws Exception {
        // 员工打开编辑表单时库存为 50；随后顾客下单扣减 2 件
        staffOrder("13900001120", 76.00, 1, 2);
        assertEquals(48, stockOf(1));

        String staleStock = objectMapper.writeValueAsString(Map.of(
                "id", 1, "name", "草莓慕斯", "category", "cake", "price", 38.0, "stock", 60, "expectedStock", 50));
        mockMvc.perform(put("/desserts").header("token", admin()).contentType(MediaType.APPLICATION_JSON).content(staleStock))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg", containsString("当前 48 件")));
        assertEquals(48, stockOf(1));

        String withoutStock = objectMapper.writeValueAsString(Map.of(
                "id", 1, "name", "草莓慕斯", "category", "cake", "price", 39.0, "description", "改了描述"));
        mockMvc.perform(put("/desserts").header("token", admin()).contentType(MediaType.APPLICATION_JSON).content(withoutStock))
                .andExpect(status().isOk());
        assertEquals(48, stockOf(1), "没改库存的保存不得回写库存");

        String freshStock = objectMapper.writeValueAsString(Map.of(
                "id", 1, "name", "草莓慕斯", "category", "cake", "price", 39.0, "stock", 60, "expectedStock", 48));
        mockMvc.perform(put("/desserts").header("token", admin()).contentType(MediaType.APPLICATION_JSON).content(freshStock))
                .andExpect(status().isOk());
        assertEquals(60, stockOf(1));
    }
}
