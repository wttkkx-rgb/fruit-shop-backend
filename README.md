# 水果店商家管理系统 · 后端

AI 水果店商家管理系统的服务端。Spring Boot 4 + MyBatis + MySQL，带一个基于 LangChain4j 的 AI 助手（自然语言查数据、生成待确认的写操作提案）。

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 运行时 | Java 25 |
| 框架 | Spring Boot 4.0.7 |
| 持久层 | MyBatis（注解 + XML 混用），MySQL 8 / InnoDB |
| 鉴权 | JWT，自定义请求头 `token` |
| 密码 | BCrypt（存量 SHA-256 账号登录时透明迁移） |
| AI | LangChain4j + DeepSeek / 阿里百炼，聊天走 SSE 流式 |
| 对象存储 | 阿里云 OSS（未配置时自动落本地磁盘） |
| 测试 | JUnit 5 + Mockito，260+ 用例 |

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

**密码**
- 新写入（注册 / 建号 / 改密 / 重置）一律 BCrypt，摘要存 `password_hash`（自带随机盐），`password_salt` 置空串。
- 存量 SHA-256(盐+明文) 账号在**登录时透明迁移**：旧算法校验通过后当场用 BCrypt 重写，无需停机刷库。新旧摘要靠 `$2` 前缀区分。

**AI 助手**
- 写操作一律只生成 `pending` 提案，落库等人确认后再执行，模型不能直接改业务表。
- 模型输出不做字符串解析，内部标识走 ThreadLocal 传递。
- 模型调用不放在事务里，避免长时间占着行锁。
- 聊天回复走 **SSE 流式**（`POST /merchant/ai-assistant/chat/stream`，事件 `delta` / `done` / `error`）。
  流式模式下 LangChain4j 的工具与完成回调跑在 HTTP 客户端线程上，ThreadLocal 不会跟随——
  工具执行器统一包了 `ContextAwareToolExecutor`，按会话 ID 从 `AiStreamContextRegistry`
  取回租户上下文；提案 ID 也改为经原子引用跨线程回传，不再依赖 ThreadLocal。
  回复里的 `[PROPOSAL_ID:…]` 内部标记由 `ProposalMarkerFilter` 在增量阶段剥除（支持标记跨块截断）。
  同步接口 `sendMessage` 保留未动，作为语义参照与兜底。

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
