# AI 经营助手接入 DeepSeek 大模型设计文档

> 日期：2026-08-12  
> 状态：已获用户批准（实现前需用户审阅本文档）  
> 适用范围：`fruit-shop-backend`（后端）与 `Website`（前端）

## 1. 背景

当前 AI 经营助手为离线分析引擎：

- `AiTopic.classify` 关键词分类 → `AiAnalyticsService` 20 个主题的真实数据统计 → `AiAssistantService.generateReply` 组装 Markdown 回复。
- 只能回答覆盖到的 20 类问题，无法自由对话，不能修改数据。

用户目标：

1. 与 AI 正常交流（自由对话，使用 DeepSeek 大模型 API）；
2. AI 能读取数据库数据回答问题（数字真实，来自 MySQL）；
3. AI 能修改数据（库存、订单、售后、商品四类），**所有写操作必须在聊天内二次确认后才执行**；
4. 在 AI 回复中直接完成修改，无需跳转对应页面。

## 2. 范围

### 2.1 包含

- 后端新增 DeepSeek 对话客户端（OpenAI 兼容接口，function calling）。
- 系统提示词 + 工具清单（只读工具自动执行；写工具生成"待确认提案"）。
- 新表 `ai_action_proposal`（提案/确认/执行/取消的完整状态机），`ai_message` 新增 `action_proposal_id` 列。
- 新端点：确认执行、取消提案。
- 前端聊天确认卡片（确认/取消按钮），执行后刷新消息展示结果。
- 未配置 Key 或调用失败时自动回退到现有离线回答。

### 2.2 不包含

- 客户数据写操作（客户保持只读）。
- 流式输出（v1 为整体返回；后续可加打字机效果）。
- 多商家真实隔离（沿用 `MerchantContext.MERCHANT_ID`，所有读写限定该商家）。
- 商品的新增/删除等复杂商品编辑（仅上下架、改价、改库存）。

## 3. 总体架构

```
前端聊天页
  │ POST /merchant/ai-sessions/active/messages
  ▼
AiAssistantService.sendMessage
  ├─ 保存用户消息
  ├─ 组装历史 + 系统提示词 + 工具清单
  ├─ DeepSeekClient.chat(...)          ──→ https://api.deepseek.com/chat/completions
  │     ├─ 返回普通文本 → 保存并返回
  │     └─ 返回 tool_calls
  │           ├─ 只读工具 → 执行并回填结果 → 再次调用模型（最多 3 轮）
  │           └─ 写工具   → 创建 AiActionProposal（待确认）→ 回复提示确认
  ▼
前端确认卡片 → POST /merchant/ai-actions/{id}/confirm
  └─ 执行写工具（更新业务表 + 记流水）→ 更新提案状态 → 追加结果消息
```

## 4. 后端设计

### 4.1 DeepSeek 配置（不提交 Key）

`application.properties` 新增（Key 占位，从环境变量读取）：

```properties
deepseek.base-url=https://api.deepseek.com
deepseek.model=deepseek-v4-flash
deepseek.api-key=${DEEPSEEK_API_KEY:}
deepseek.timeout-seconds=60
```

- `DEEPSEEK_API_KEY` 为空时，`AiAssistantService` 直接走离线回答，不发起外部调用。
- 本机联调用 `$env:DEEPSEEK_API_KEY='sk-...'` 后启动后端；Key 不进入 git。
- 依赖：使用 Spring Framework 自带 `RestClient`（`spring-web` 已随 `spring-boot-starter-webmvc` 引入），**不新增 Maven 依赖**；JSON 用 Jackson。

### 4.2 新服务 `DeepSeekClient`

职责：封装 `POST {base-url}/chat/completions`。

- 请求体：`model`、`messages`、`tools`、`tool_choice: "auto"`、`max_tokens`（默认 4096）。
- 响应解析：`choices[0].message`，支持 `content`、`reasoning_content`（推理模型，忽略）、`tool_calls`。
- 超时与异常：网络失败/超时/非 2xx 时抛出 `DeepSeekException`，由上层回退离线回答并提示"大模型服务暂不可用，已使用本地分析"。
- 测试：单元测试用 Mockito mock 该客户端，不发起真实网络请求。

### 4.3 系统提示词

内容要点（写入代码常量）：

- 角色：水果店商家 AI 经营助手，使用当前商家的真实数据回答问题。
- 只读：需要数据时调用对应只读工具，用返回的真实数字回答，禁止编造。
- 写操作：**必须先调用写工具生成提案，等用户确认后再执行；不要假装已执行**。
- 风格：简洁中文、可用 Markdown 表格；不确定时如实说明。

### 4.4 工具清单（function calling schema）

只读工具（自动执行，结果回填给模型）：

| 工具 | 参数 | 数据来源 |
| --- | --- | --- |
| `query_overview` | 无 | `AiAnalyticsService.todayOverview()` |
| `query_inventory` | `keyword?` | 商品库存（低库存优先） |
| `query_hot_products` | `days?=7` | `AiAnalyticsService.hotProducts()` |
| `query_orders` | `status?` | 订单列表（状态过滤） |
| `query_after_sales` | `status?` | 售后列表 |
| `query_products` | `keyword?` | 商品列表 |
| `query_customers` | `keyword?` | 客户列表（只读） |
| `query_logistics` | 无 | 物流风险单 |

写工具（**只生成提案，不执行**）：

| 工具 | 参数 | 执行内容 |
| --- | --- | --- |
| `update_stock` | `productId, newStock, reason` | `productMapper.updateStock` + `stock_record` 流水（`adjustmentType=set`） |
| `ship_order` | `orderId, shippingCompany, trackingNo?` | 新增 `shipping` 记录 + 订单状态改 `shipped` |
| `update_order_status` | `orderId, status` | `orderMapper.updateStatus`（白名单：`shipped`/`completed`/`cancelled`） |
| `process_after_sales` | `afterSalesId, status, remark?` | `afterSalesMapper.updateStatus`（白名单：`approved`/`rejected`/`completed`） |
| `update_product_status` | `productId, status` | `productMapper.updateStatus`（白名单：`onSale`/`offSale`） |
| `update_product_price` | `productId, price` | `productMapper.update`（价格 > 0） |

### 4.5 提案数据模型

新表（SQL 迁移文件 `database/mysql/04_ai_action_proposal.sql`，同时更新 `01_schema.sql` 与 `02_seed_data.sql` 同步逻辑）：

```sql
CREATE TABLE ai_action_proposal (
  id VARCHAR(40) NOT NULL,
  merchant_id VARCHAR(32) NOT NULL,
  session_id VARCHAR(40) NOT NULL,
  tool_name VARCHAR(50) NOT NULL,
  args_json TEXT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'pending',
  result TEXT NULL,
  operator VARCHAR(50) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  executed_at DATETIME NULL,
  PRIMARY KEY (id),
  KEY idx_proposal_session (session_id, status),
  KEY idx_proposal_merchant (merchant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
```

`ai_message` 新增列（开发库一次性迁移；`04_ai_action_proposal.sql` 内提供 `ALTER TABLE` 与幂等判断，重复执行不报错）：

```sql
ALTER TABLE ai_message ADD COLUMN action_proposal_id VARCHAR(40) NULL;
```

（`AiMessage` pojo、`AiMessageMapper.insert` 同步增加该字段。）

### 4.6 写操作执行器 `AiActionExecutor`

- `execute(AiActionProposal proposal, String operator)`：按 `toolName` 分派到对应 Mapper，参数二次校验（`productId`/`orderId`/`afterSalesId` 必须存在且属于当前商家；状态值白名单；价格/库存数值范围）。
- 执行成功后：更新提案 `status=executed`、写 `result`、`executed_at`、`operator`。
- 业务表联动：`update_stock` 同时写 `stock_record`；`ship_order` 同时写 `shipping` 并更新订单状态；`process_after_sales` 更新售后状态与商家备注。
- 幂等：提案 `status != pending` 时拒绝再次执行。

### 4.7 对话路由改造（`AiAssistantService`）

- `sendMessage` 现有事务保存用户消息逻辑保留。
- 新增 `generateReplyWithDeepSeek(content)`：
  1. 组装 `messages`：系统提示词 + 会话最近 20 条消息（用户/助手，去除过长历史）+ 当前用户消息；
  2. 调 `DeepSeekClient.chat`（带工具）；
  3. 循环处理 `tool_calls`（最多 3 轮）：
     - 只读工具 → 执行，把结果作为 `tool` 消息回填；
     - 写工具 → 创建提案（`status=pending`），把"提案已生成，等待用户确认"回填，并**结束循环**；
  4. 最终文本作为助手消息保存。
- 提案与消息关联：写工具生成的助手消息记录 `action_proposal_id`。
- 会话列表/历史/清空逻辑兼容新字段（删除会话时 `ai_message` 级联删除，提案按 `session_id` 一并删除）。
- 回退：`DEEPSEEK_API_KEY` 为空、`DeepSeekException` 或返回异常 → 走原 `generateReply(content)` 离线路径，回复追加提示。

### 4.8 新端点（`AiActionController`）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/merchant/ai-actions/{id}/confirm` | 确认执行：校验提案属于当前商家且 `pending` → 执行 → 返回执行结果 |
| POST | `/merchant/ai-actions/{id}/cancel` | 取消提案（`status=cancelled`） |
| GET | `/merchant/ai-actions/session/{sessionId}` | 按会话查提案（前端渲染确认卡片用） |

确认后追加一条助手消息说明执行结果，前端刷新消息列表。

## 5. 前端设计

### 5.1 消息渲染

- 普通文本/表格：沿用现有 `react-markdown` 渲染。
- 助手消息含 `actionProposalId` 时，在气泡下方渲染"待确认操作"卡片：
  - 展示工具对应的可读说明（如"调整库存：云南蓝莓 → 50 件"）与参数摘要；
  - **确认** / **取消** 按钮；确认中禁用防重复点击；
  - 取消后按钮消失并提示"已取消"。

### 5.2 数据流

- 确认：`POST /merchant/ai-actions/{id}/confirm` → 成功后刷新 `getAIConversation()`，展示结果消息。
- 取消：`POST /merchant/ai-actions/{id}/cancel` → 刷新会话。
- 会话切换/新建：按 `getAIConversation()` 返回的消息渲染，提案状态由消息附带字段决定。

## 6. 错误处理

- DeepSeek 超时/失败：回退离线回答，前端提示"大模型服务暂不可用"。
- 工具参数非法：不创建提案，回复说明并请用户重新描述。
- 确认时提案已非 `pending`：返回明确错误，前端提示并刷新。
- 写操作事务：业务表更新与提案状态更新在同一事务；失败回滚并返回错误。

## 7. 安全

- API Key 仅存后端环境变量，不进入 git、不返回前端。
- 所有查询与写操作限定 `merchant_id = MERCHANT0001`（当前商家）。
- 写工具参数白名单校验（状态枚举、价格/库存范围）。
- 提案确认接口校验归属与状态，防止跨会话操作。

## 8. 测试与验证

1. 单元测试：`DeepSeekClient`（mock HTTP）、工具 schema 定义、`AiActionExecutor`（各写工具 + 参数校验 + 幂等）、提案状态机、`AiAssistantService` 路由（mock `DeepSeekClient`，覆盖：普通文本、只读工具循环、写工具生成提案、回退离线）。
2. 迁移：本地 MySQL 执行 `04_ai_action_proposal.sql` 与 `ALTER TABLE`。
3. 端到端（真实 Key，环境变量注入）：
   - "查一下当前库存" → 返回真实库存表；
   - "帮我把云南蓝莓库存改成 50" → 出现确认卡片 → 确认 → 库存更新、`stock_record` 有流水、提案 `executed`；
   - "把订单 ORD... 发货" → 确认 → 订单状态与 `shipping` 更新；
   - 取消提案 → 状态 `cancelled`，数据未变；
   - 未配 Key 场景 → 回退离线回答。
4. 前端：`npm run build` 通过；聊天确认卡片交互正常。

## 9. 验收标准

- 自由对话可用（DeepSeek），回答引用真实数据库数字。
- 四类写操作（库存/订单/售后/商品）均需聊天内二次确认才执行。
- 确认后业务数据真实变更，且有操作记录（库存流水/提案记录）。
- 未配置 Key 时系统仍可用（离线回退）。
