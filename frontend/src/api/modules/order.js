import http from '@/utils/http'

const blank = (v) => v === '' || v === null || v === undefined

/**
 * 分页查询订单（status 为 0「待支付」时也要带上，不能用 || 判空）
 * @param {object} [config] axios 配置，如 { silent: true } 不弹全局错误提示
 */
export const queryPageApi = (orderNo, customerName, status, begin, end, page, pageSize, config = {}) =>
  http.get('/orders', {
    params: {
      orderNo: orderNo || undefined,
      customerName: customerName || undefined,
      status: blank(status) ? undefined : status,
      begin: begin || undefined,
      end: end || undefined,
      page,
      pageSize,
    },
    ...config,
  })

/** 根据 ID 查询订单详情 */
export const queryByIdApi = (id) => http.get(`/orders/${id}`)

/**
 * 员工代客下单（目前没有页面调用）：请求体与商城下单相同
 * { customerName, phone, address, items: [{ productId, productName, price, qty }], totalAmount }，
 * 服务端按商品库价格重算并扣减库存，金额不一致会拒单；返回 { id, orderNo, amount }
 */
export const addApi = (order) => http.post('/orders', order)

/** 修改订单（目前没有页面调用）：只能改进行中订单的联系人、电话、地址；明细、金额、状态不可改 */
export const updateApi = (order) => http.put('/orders', order)

/** 订单状态流转（后端校验流转规则；取消时回补库存） */
export const updateStatusApi = (id, status) =>
  http.put('/orders/status', null, { params: { id, status } })

/** 删除订单 */
export const deleteByIdApi = (id) => http.delete(`/orders?id=${id}`)
