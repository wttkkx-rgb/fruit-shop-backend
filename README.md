# 水果店商家管理系统 · 后端

AI 水果店商家管理系统的服务端。Spring Boot 4 + MyBatis + MySQL，带一个基于 LangChain4j 的 AI 助手（自然语言查数据、生成待确认的写操作提案）。

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 运行时 | Java 25 |
| 框架 | Spring Boot 4.0.7 |
| 持久层 | MyBatis（注解 + XML 混用），MySQL 8 / InnoDB |
| 鉴权 | JWT，自定义请求头 `token` |
| AI | LangChain4j + DeepSeek / 阿里百炼 |
| 对象存储 | 阿里云 OSS（未配置时自动落本地磁盘） |
| 测试 | JUnit 5 + Mockito，216 个用例 |

## 跑起来

```bash
# 1. 建库（脚本在前端仓库的 database/mysql/ 下）
mysql -uroot -p --default-character-set=utf8mb4 -e "CREATE DATABASE ai_fruit_store"
mysql -uroot -p --default-character-set=utf8mb4 ai_fruit_store < ../Website/database/mysql/01_schema.sql
mysql -uroot -p --default-character-set=utf8mb4 ai_fruit_store < ../Website/database/mysql/02_seed_data.sql

# 2. 配置本地凭据（该文件已被 .gitignore 忽略，不会提交）
cp src/main/resources/application-local.properties.example src/main/resources/application-local.properties

# 3. 启动，默认 8080
mvn spring-boot:run
```

数据库连接、AI Key、OSS 凭据都从 `application-local.properties` 或环境变量读，代码里没有硬编码。

## 目录结构

```
src/main/java/com/itwangkai/
├── controller/   14 个 REST 控制器
├── service/      业务层，AI 相关集中在 Ai* 几个类
├── mapper/       MyBatis 接口，SQL 在 resources/mapper/*.xml
├── interceptor/  登录校验 + 管理员校验
├── config/       Web / AI / OSS 配置
├── common/       Result 统一返回、分页参数
└── utils/        角色归一化、ID 生成等
```

## 几个设计上的取舍

**鉴权**
- 白名单是集合精确匹配，不是路径前缀包含 —— 前缀包含在加路由时容易静默失效。
- 拦截器 fail-closed：拿不到角色就当普通员工，不放行。
- `merchantId` / `role` 只从 JWT 解析进 ThreadLocal，不接受前端传入。

**AI 助手**
- 写操作一律只生成 `pending` 提案，落库等人确认后再执行，模型不能直接改业务表。
- 模型输出不做字符串解析，内部标识走 ThreadLocal 传递。
- 模型调用不放在事务里，避免长时间占着行锁。

**分页**
- 7 个列表接口统一走后端分页 + 筛选下推，单页上限 200 条。

## 测试

```bash
mvn test
```

涉及真实模型的用例有环境变量守卫（`LLM_API_KEY`），没配就自动跳过，不会在 CI 里乱花钱。

## 已知未做

- 商家入驻 / 多商家隔离只有名义上的 `merchant_id`，全库只有一个商家。
- 通知只接了库存预警一条链路，新订单和新售后由 C 端产生，本仓库没有入口。
- 业务失败返回 HTTP 200 + `code` 字段，不是标准 REST 语义。
