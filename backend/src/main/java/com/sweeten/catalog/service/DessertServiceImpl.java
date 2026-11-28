package com.sweeten.catalog.service;

import com.sweeten.catalog.mapper.DessertMapper;
import com.sweeten.catalog.model.Dessert;
import com.sweeten.catalog.model.DessertQueryParam;
import com.sweeten.common.exception.BusinessException;
import com.sweeten.common.exception.DuplicateException;
import com.sweeten.common.exception.NotFoundException;
import com.sweeten.common.paging.PageHelperUtils;
import com.sweeten.common.paging.PageResult;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DessertServiceImpl implements DessertService {

    private final DessertMapper dessertMapper;

    @Override
    @Cacheable(value = "dessert:list", key = "'page_' + #queryParam.page + '_' + #queryParam.pageSize + '_' + #queryParam.name + '_' + #queryParam.category")
    public PageResult<Dessert> page(DessertQueryParam queryParam) {
        return PageHelperUtils.executePage(queryParam.getPage(), queryParam.getPageSize(),
                () -> dessertMapper.list(queryParam));
    }

    @Override
    public List<Dessert> listByCategory(String category) {
        return dessertMapper.listByCategory(category);
    }

    @Override
    @Cacheable(value = "dessert:list", key = "'detail_' + #id")
    public Dessert getById(Integer id) {
        return dessertMapper.getById(id);
    }

    @Transactional(rollbackFor = {Exception.class})
    @Override
    @CacheEvict(value = "dessert:list", allEntries = true)
    public void save(Dessert dessert) {
        // 未填写的计数字段按 0 入库（insert 会显式写入 NULL，覆盖表默认值）
        if (dessert.getSales() == null) dessert.setSales(0);
        if (dessert.getStock() == null) dessert.setStock(0);
        if (dessert.getStatus() == null) dessert.setStatus(1);
        dessert.setCreateTime(LocalDateTime.now());
        dessert.setUpdateTime(LocalDateTime.now());
        try {
            dessertMapper.insert(dessert);
        } catch (DuplicateKeyException e) {
            throw new DuplicateException("甜品名称「" + dessert.getName() + "」已存在");
        }
    }

    @Transactional(rollbackFor = {Exception.class})
    @Override
    @CacheEvict(value = "dessert:list", allEntries = true)
    public void update(Dessert dessert) {
        dessert.setUpdateTime(LocalDateTime.now());
        int rows;
        try {
            rows = dessertMapper.updateById(dessert);
        } catch (DuplicateKeyException e) {
            throw new DuplicateException("甜品名称「" + dessert.getName() + "」已存在");
        }
        if (rows == 0) {
            Dessert current = dessertMapper.getById(dessert.getId());
            if (current == null) {
                throw new NotFoundException("甜品", dessert.getId());
            }
            // 带 expectedStock 的修改：库存在表单打开后被下单扣减 / 取消回补改变了，拒绝用旧值覆盖
            throw new BusinessException("库存已发生变化（当前 " + current.getStock() + " 件），请刷新后重新填写库存再保存");
        }
    }

    @Transactional(rollbackFor = {Exception.class})
    @Override
    @CacheEvict(value = "dessert:list", allEntries = true)
    public void deleteById(Integer id) {
        dessertMapper.deleteById(id);
    }

    @Override
    public List<Map<String, Object>> countByCategory() {
        return dessertMapper.countByCategory();
    }

    @Override
    public List<Dessert> listOnSale() {
        return dessertMapper.listOnSale();
    }

    @Transactional(rollbackFor = {Exception.class})
    @Override
    @CacheEvict(value = "dessert:list", allEntries = true)
    public void updatePrice(Integer id, Double price, Double originalPrice) {
        Dessert dessert = new Dessert();
        dessert.setId(id);
        dessert.setPrice(price);
        dessert.setOriginalPrice(originalPrice);
        dessert.setUpdateTime(LocalDateTime.now());
        if (dessertMapper.updatePrice(dessert) == 0) {
            throw new NotFoundException("甜品", id);
        }
    }

    @Override
    @CacheEvict(value = "dessert:list", allEntries = true)
    public boolean deductStock(Integer id, Integer qty) {
        if (id == null || qty == null || qty < 1) {
            return false;
        }
        return dessertMapper.deductStock(id, qty) > 0;
    }

    @Override
    @CacheEvict(value = "dessert:list", allEntries = true)
    public void restoreStock(Integer id, Integer qty) {
        if (id == null || qty == null || qty < 1) {
            return;
        }
        dessertMapper.restoreStock(id, qty);
    }
}
