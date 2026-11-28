# 高清商品实拍（1536×1024）

本目录是 [product-photos/](../product-photos/MANIFEST.md) 那批 206–267 px 过渡图对应的**高清版**：
一律 1536×1024 PNG，可作为商品详情页（按 600 CSS px 显示）与后续裁切的源图。
[product-photos/MANIFEST.md](../product-photos/MANIFEST.md) §3 里「正式上线前应换成 ≥1200 px 实拍图」指的就是这一批。

图已上传阿里云 OSS，前端可直接引用下表地址：

- bucket：`yuka-javaweb`（`oss-cn-beijing`），对象前缀 `desserts/`
- 对象名与本地文件名一一对应（仅把下划线换成连字符）
- Cache-Control：`public, max-age=604800`

## 文件对照

| 文件 | 原文件名 | OSS 地址 |
| --- | --- | --- |
| `iced_coffee.png` | 冰咖啡与咖啡豆静物 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/iced-coffee.png |
| `cocoa_croissant.png` | 可可尘覆巧克力羊角酥 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/cocoa-croissant.png |
| `tiramisu.png` | 可可薄荷提拉米苏甜点静物 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/tiramisu.png |
| `matcha_latte.png` | 奶油色系冰抹茶拿铁静物 恒一 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/matcha-latte.png |
| `lava_cake.png` | 熔岩巧克力蛋糕与莓果 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/lava-cake.png |
| `oatmeal_bread.png` | 燕麦全麦面包静物 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/oatmeal-bread.png |
| `red_velvet.png` | 红丝绒蛋糕切片与薄荷点缀 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/red-velvet.png |
| `mango_crepe.png` | 芒果千层蛋糕静物甜点 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/mango-crepe.png |
| `blueberry_cake.png` | 蓝莓芝士蛋糕切片 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/blueberry-cake.png |
| `pork_floss.png` | 金黄肉松沙拉酱面包卷 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/pork-floss.png |
| `croissant_coffee.png` | 金黄酥脆可颂与香浓咖啡 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/croissant-coffee.png |
| `orange_juice.png` | 阳光下的鲜榨橙汁与多汁橙子 | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/orange-juice.png |
| `../product-photos/strawberrycake.png` | strawberrycake.png | https://yuka-javaweb.oss-cn-beijing.aliyuncs.com/desserts/strawberry-cake.png |

> 草莓蛋糕那张与 `product-photos/strawberrycake.png` 是同一个文件（SHA-256 一致，2.1 MB），
> 所以这里不重复存放，OSS 对象是 `desserts/strawberry-cake.png`。

## 与商品记录的对应关系

本目录只负责「图」这一层，**没有写任何商品记录**。要真正切换展示，仍按
[product-photos/MANIFEST.md](../product-photos/MANIFEST.md) §4 的步骤：上传/确认地址 → 按 `name` 更新
`dessert.image` → 同步 `backend/sql/seed/orders_and_dessert.sql` → 把 `VITE_PRODUCT_IMAGE_UNIFORM` 置为 `false`。

这里 12 张与 17 款商品**不是一一覆盖**：荸荠酥、焦糖布丁、香草/抹茶冰淋淇、草莓慕斯蛋糕等仍只有低清过渡图；
同时 `croissant_coffee.png`、`cocoa_croissant.png` 都是可颂类，落到哪一款商品需按实际菜单确认后再改库。
