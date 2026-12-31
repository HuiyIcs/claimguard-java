# ClaimGuard · 企业报销智能审核系统

**ClaimGuard 帮员工提交和跟踪报销申请，帮财务查重复票据、核对费用标准，找出需要人工复核的单据。** 员工和审核人使用各自的工作台。每次退回、补件和审批都保留记录，方便双方核对处理进度。

[查看演示步骤](docs/WORKSPACE.md) · [本地运行](#本地运行) · [审核流程](#整体流程) · [评测与已知局限](docs/EVALUATION.md)

## 一笔 120 元的采购为什么需要复核？

员工申请报销一批办公椅垫。票号已填，金额也没有超限，申请里却有两处信息对不上。

| 业务用途 | 消费描述 | 处理结果 |
| --- | --- | --- |
| 仅供北京办公室使用 | 全部配发至广州办公室 | 转人工，核实实际收货单位 |
| 仅供北京办公室使用 | 全部配发至北京办公室 | 对照单自动通过 |

这是本地合成样例的[复测记录](docs/EVALUATION.md)。早期版本漏掉了第一张单。后来，系统增加了 Java 规则，专门比对同一条明细中明确限定的使用单位和配发单位。对于更灵活的文字描述，模型可以提出疑点，由财务结合原始材料判断。

## 谁在使用这个系统？

| 员工工作台 | 财务工作台 |
| --- | --- |
| 填写费用明细、上传票据、查询进度，按退回原因在原单补件重提。 | 从审核队列发起预审，查看规则命中项、模型建议和制度原文，处理需要人工判断的单据。 |
| ![员工报销概览](docs/images/employee.png) | ![财务审核队列](docs/images/finance.png) |

**主管和财务负责人**参与大额审批。进入人工流程的申请超过 3,000 元时，先由部门主管初审。超过 10,000 元时，再交财务负责人终审。管理员负责维护账号和岗位，不能代替审批人处理报销单。

## 一张报销单怎样走完流程？

1. **提交申请。** 员工填写金额、费用类别、用途和票号。网络重试时，后端通过幂等键和请求摘要识别同一次提交，避免重复建单。
2. **核对票据与金额。** 财务发起预审后，Java 规则检查报销时限、票据要求和限额，按票号查找关联的历史单据。比如工作餐共 160 元、两人用餐，核对标准时使用人均 80 元。
3. **查制度、读说明。** 除硬规则直接驳回等情况外，Agent 可以读取本单、检索制度和汇总金额。模型根据单据和适用条款给出结构化建议，后端校验引用和风险码。
4. **决定下一步。** 系统可以自动通过、退回补件、转人工复核或按硬规则驳回。模型没有写库和审批工具，不能降低规则要求。模型单独建议驳回或运行异常时，交给人工处理。
5. **追溯结果。** 员工查看进度和公开意见。审核人可以回看补件前后的处理记录，校验审计链。

| 新建报销 | 查找适用制度 | 审批与审计 |
| --- | --- | --- |
| ![新建单据](docs/images/form.png) | ![混合检索结果](docs/images/rag.png) | ![审计校验](docs/images/detail.png) |

> 这是一个使用合成数据的本地演示项目。仓库不包含运行中的数据库。首次启动后请[从空库创建第一张单据](docs/WORKSPACE.md#从空库开始)。票号核对不包含发票验真，审批通过后也不会触发真实打款。

## 关键实现与验证

- **[混合检索](src/main/java/com/claimguard/policy/HybridSearch.java)** 将 12 条合成制度按条款组织，用 RRF 融合 BM25 和向量检索的排名。审核时按费用类别筛选条款，通过 [Prompt](src/main/resources/prompts/claim_review_system.txt) 限制引用范围，并在 Java 中复核模型返回的编号。
- **[并发审核](src/main/java/com/claimguard/service/ClaimService.java)** 通过 MySQL 条件更新获取限时令牌，在事务外调用模型，写回时检查令牌、截止时间和单据版本，防止迟到的结果覆盖新结论。
- **[票据查重](src/main/java/com/claimguard/persistence/mapper/ClaimItemMapper.java)** 将逐单读取历史明细改为按票号批量查询。独立 MySQL 对照测试中，1,000 张合成历史单、单个票号命中一次，查重阶段的 SELECT 从 1,001 次降至 1 次。

29 张合成规则回归样例的路由和问题集均匹配 29 张。真实本地模型的历史对照、失败样例与局限见[评测说明](docs/EVALUATION.md)。云端模型未验证。

## 技术栈

| 层 | 选型 |
|---|---|
| 语言 / 构建 | Java 17、Maven |
| 前端 | Vue 3、TypeScript、Element Plus、ECharts、Vite |
| 身份鉴别 | Spring Security、JWT、BCrypt |
| 后端框架 | Spring Boot 3.5.10、Spring MVC |
| Agent | Spring AI Alibaba Agent Framework 1.1.2.2（`ReactAgent`、`RedisCheckpoints` / `MemorySaver`） |
| 模型接入 | Spring AI Ollama 1.1.2（local，免费本地推理），DashScope Starter 1.1.2.3（默认，需密钥） |
| 持久层 | MyBatis-Plus 3.5.12、MySQL 8、Flyway |
| 测试 | JUnit 5、Spring Boot Test、H2（MySQL 模式） |

桌面启动器启用独立 MySQL 8、Redis 和本机 Ollama。Redis 保存 Agent 检查点，MySQL 管理账号、报销单、附件、审批和审计。幂等与并发控制依靠数据库约束、行锁和版本号。Windows OCR 仅为录入提供建议，须由员工确认。

## 整体流程

```mermaid
flowchart TD
    E["员工提交报销单"] --> S["幂等建单，保存明细与附件"]
    S --> F["财务发起预审"]
    F --> R["票据查重和 Java 规则检查"]
    R -->|硬规则驳回| G["后端决策与证据校验"]
    R -->|需要模型复核| A["ReactAgent 只读工具调用"]
    A --> P["读取本单、检索制度、汇总金额"]
    P --> M["Qwen3 生成结构化建议"]
    M --> G
    A -->|调用失败| H["人工复核与分级审批"]
    G -->|需人工判断| H
    G -->|缺少材料| B["退回补件"]
    H -->|退回| B
    B -->|原单重提| F
    G -->|自动通过或规则驳回| T["记录审批结果"]
    H -->|通过或驳回| T
```

每个状态变更都会写入审计记录。补件重提保留原单号和附件，递增版本并切换 Agent 线程。财务审批时，后端重新校验角色、部门、单据状态与版本。

## 撤回、故障重试与岗位缺人

- 员工可撤回待审核、待补件及待人工复核的本人申请。后端校验版本、状态和审核租约，同一事务关闭旧待办并写审计。原单号、附件和轨迹保留。修改后重新提交，版本递增，重新走审核流程。已通过和已驳回的申请不能撤回。
- 模型调用或结构化输出解析失败，系统先转人工。财务可保留人工流程，或在尚未处理时主动重试一次。关闭旧任务、递增版本、切换线程、领取审核资格和记录事件在同一事务内完成。再次失败保留人工入口。正常人工复核或政策冲突不能重试刷结论。
- 主管按部门及角色共享待办。无人具备权限时，管理员通过岗位检查查看缺口并补配人员，不能查看单据或代为审批。启用符合条件的账号后，原任务对接替人可见，无需绕过审批节点。
- 消息中心由已提交的审计事件生成，已读状态存于 `cg_notice_read`，不修改历史审计。员工只读本人动态，审核人只读当前有权处理的待办。前台页面每 30 秒刷新站内消息，也支持手动刷新。暂未接入外部消息渠道或服务端分页。

## 同一张单如何避免重复审核

财务发起审核时，后端用一条条件 UPDATE 在 cg_claim 上登记令牌和到期时间。仅待审核且无有效租约的单据可进入规则和 Agent 阶段。其他请求会收到 HTTP 409 和 `review_in_progress`。前端通过 `reviewing` 显示审核进度，员工和财务都拿不到令牌。单据的业务版本在结果提交时才递增。

领取后即提交事务，推理期间不持有单据行锁。完成时重新校验版本、状态、令牌和截止时间，结果、人工任务和审计事件在同一事务中写入。模型异常按既有策略转人工。流程本身异常时按令牌释放，进程中断则等租约过期后由财务重新发起，使用新的 Agent 线程。

`CLAIMGUARD_REVIEW_LEASE_SECONDS` 默认为 300 秒。采用固定期限，无后台续期或自动重跑。超时后旧请求可能仍在推理，但不能提交结果或清除接替者的租约。一次 Agent 审核可能包含多次模型请求。

## Agent 设计

### ReactAgent

`ClaimAgentConfiguration` 注册 `ReactAgent`：

- `name = claim_review_agent`；
- 系统提示词在 `src/main/resources/prompts/claim_review_system.txt`；
- `methodTools(ClaimReviewTools)` 注册三个只读工具；
- `outputType(AgentReviewOutput.class)` 使用结构化输出；
- 桌面版用 `RedisCheckpoints`，未启用 Redis 时用 `MemorySaver`。首次审核用单号，补件后用 `单号:v版本` 作为线程 ID；
- 设置单次工具执行超时。

### 只读工具

| 工具 | 作用 |
|---|---|
| `get_claim` | 按 claim_id 读取报销单和行项目 |
| `search_policy` | 检索企业制度，返回 `policy_id`、标题、正文 |
| `calculate_totals` | 汇总报销单总额和行项目数量 |

`ReactAgentReviewer` 把单号写入服务端 RunnableConfig 元数据。查单与金额汇总通过 ToolContext 读取并比对，缺失或不匹配时拒绝读取。工具类没有审批、写入、修改数据库的方法。模型输出的是建议，不拥有最终决定权。

### 制度依据与数值核对

每次 Agent 执行创建独立的 ReviewEvidence。它记录预先提供的制度原文及本轮检索真正返回的条款，校验结构化引用和说明中的制度编号。范围错误、未提供的编号或高风险与通过建议冲突时，转人工核对。该校验不能证明条款语义支持结论，也不能保证识别所有自然语言矛盾。

票据门槛和票号填写情况由同一份 Java 规则计算，随审核事件保存，前端从事件读取。模型只在标记语义风险时保留对应的待核实说明。PurposeScope 额外检查同一明细中明确限定的使用单位与配发去向，命中只转人工。

### 结构化输出和解析

模型输出由 `AgentReviewOutput` 约束，解析层会：

- 兼容模型返回的 camelCase / snake_case 字段；
- 校验 action、riskLevel 和 confidence 的合法范围；
- 校验模型引用的 `policy_id` 是否存在于制度库，虚构引用会强制 `requiresHuman=true`；
- 解析失败或模型调用异常时，由 `ClaimReviewOrchestrator` **fail-closed 转人工复核**。

硬驳回单直接跳过模型，减少不必要调用。模型无法把确定性 `REJECT` 或 `HUMAN_REVIEW` 降级为自动通过；模型单独建议 `REJECT` 时也只能转人工，最终由硬规则和人工负责。

### HITL 的实现边界

当前采用**系统级人工复核（HITL）**：Agent 只读审核，后端创建 `cg_review_task`，人工 API 携带版本号审批。没有使用 Spring AI Alibaba 的 `HumanInTheLoopHook` 作为工具审批钩子，因为当前模型没有写工具，业务上的审批点应该在报销单状态机而不是工具调用上。这个取舍减少了审批入口和安全边界，也便于把权限、审计和人工审批放在同一个后端流程里。

### 制度检索

12 条合成制度同时用于规则配置和检索。桌面版 `HybridSearch` 用 BM25 与本地 `qwen3-embedding:0.6b` 做两路召回，按余弦相似度排列向量结果，通过倒数排名融合（RRF，k=60）合并。制度向量按进程缓存，向量调用失败时退回 BM25。Agent 按本单费用类别过滤后获取最多 3 条，制度手册的智能检索返回前 5 条。没有部署向量数据库，尚无混合检索相对 BM25 的效果对照。

## 后端设计

### 数据表

Flyway 迁移在 `src/main/resources/db/migration/`，包含 V1 核心业务表、V2 账号与审批扩展、V3 票号查重索引、V4 智能审核租约和 V5 故障重试与消息已读记录。

- `cg_claim`：报销单主记录，保存幂等键、请求哈希、状态、版本号和 `thread_id`；
- `cg_claim_item`：报销单行项目；
- `cg_review_task`：人工审批任务；
- `cg_account`、`cg_receipt`、`cg_inference` 分别保存账号、票据图片与聊天请求观测记录；
- `cg_audit_event`：只追加审计事件，按 `(claim_id, seq)` 唯一。

### 幂等

`ClaimService.submit`：

1. 对请求内容计算 SHA-256；
2. 按 `idempotency_key` 查询已有记录：哈希一致返回原记录，哈希不一致返回冲突；
3. 并发首次请求同时到达时，由数据库唯一约束决出胜者，失败方再读取胜者记录并返回；
4. 同一 `claim_id` 使用不同幂等键提交返回冲突。

### 重复票据核对

提交幂等处理同一请求重试。票据查重用于发现不同报销请求使用同一票号，或一张单的多笔费用使用同一票号。审核时，后端对非空票号去重，再用一次参数化查询查找关联单据。空票号跳过历史查询，缺票规则照常执行。已驳回、已撤回单不参与查重，重新提交后恢复检查。重复提示交由人工核实，财务可展开关联明细和附件。见 [MySQL 验证记录](docs/EVALUATION.md)。

### 并发和事务

- 审核路由和人工决策使用 `WHERE claim_id = ? AND version = ? AND status = ?` 条件更新；
- 需要串行化同一单据的状态迁移时使用 `SELECT ... FOR UPDATE`；
- LLM 调用不放在数据库事务里，避免长时间占用连接和锁；模型返回后再用版本号校验落库，保证并发下只有一个请求能更新成功；
- 审批任务的更新和审计事件写入与状态迁移在同一事务内。

### 审计账本

每条事件包含 `claim_id`、`seq`、`event_type`、`actor`、`payload`、`created_at`、`prev_hash` 和 `event_hash`。`event_hash` 由前一个事件哈希和当前事件内容计算 SHA-256 得到，提供 `/audit/verify` 校验接口。`AuditLedgerService` 只暴露追加和查询，不提供修改审计事件的业务方法。

边界：当前是应用层 append-only + 数据库权限模型；如果数据库管理员可以任意改写整条链，仍需外部 WORM 存储或更强的数据库审计来控制。测试验证了应用能发现单条载荷被改写。

## REST API

先向 `POST /api/login` 发送 `{"username":"employee","password":"本机演示密码"}`，后续请求带 `Authorization: Bearer <token>`。首次启动创建演示账号，详见 [工作台说明](docs/WORKSPACE.md)。员工仅能访问本人单据。财务发起审核，主管限本部门，财务负责人处理大额终审。每个审批节点均校验角色。管理员管理账号，无单据访问权限。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET / POST | `/api/admin/accounts` | 账号列表与新增 |
| POST | `/api/admin/accounts/{id}` | 编辑、重置密码或停用账号 |
| GET | `/api/monitor` | 最近 100 次聊天调用，财务、财务负责人和管理员可见 |
| GET | `/api/search?q=关键词` | 制度检索结果与实际检索模式 |
| POST | `/api/ocr` | 本机识别票据图片 |
| POST | `/api/applications` | 携带图片的幂等提交，JSON 含 claim、files |
| POST | `/api/claims/{id}/withdraw` | 员工撤回自己的非终态申请，携带 expected_version，智能审核进行中不可撤回 |
| POST | `/api/claims/{id}/resubmit` | 原申请人携带 expected_version 补件或撤回后重提 |
| POST | `/api/claims/{id}/retry` | 财务对模型故障转人工的未处理单重试，每次提交最多一次，携带 expected_version |
| GET | `/api/notices` | 员工的本人动态，或当前审核岗位有权处理的待办 |
| POST | `/api/notices/{id}/read` | 按当前账号幂等标记已读 |
| GET | `/api/admin/coverage` | 管理员查询无人可处理的岗位、部门和待办数 |
| GET | `/api/claims/{id}/receipt-matches` | 按当前票号查询关联单号，仅限财务审核和财务负责人 |
| GET | `/api/claims/{id}/receipts` | 票据列表，路径后追加票据 UUID 查看图片 |
| GET | `/api/claims/{id}/checkpoints` | 财务查询线程、存储类型及检查点数 |
| GET | `/api/me` | 当前账号、工号、部门和角色 |
| GET | `/api/policies` | 制度编号、名称和正文 |
| GET | `/api/claims` | 员工返回本人单据，财务返回全部单据 |
| GET | `/api/claims/{claimId}/feedback` | 公开审批意见与本轮补件清单，含明细编号、字段、来源和填写说明 |
| GET | `/api/reviews/received` | 待审核队列 |
| POST | `/api/claims` | 提交报销单（Header：`Idempotency-Key`）。新建返回 201，重放返回 200 |
| GET | `/api/claims/{claimId}` | 查询报销单和当前状态 |
| POST | `/api/claims/{claimId}/review` | 领取审核资格后执行规则与 Agent，持久化路由。正在审核时返回 409 |
| GET | `/api/reviews/pending` | 查询待人工审批的报销单 |
| POST | `/api/claims/{claimId}/decision` | 人工审批，需携带 `expected_version` |
| GET | `/api/claims/{claimId}/audit` | 查询审计事件 |
| GET | `/api/claims/{claimId}/audit/verify` | 校验哈希链 |

提交请求示例：

```json
{
  "claim_id": "CLM-0001",
  "employee_id": "EMP-001",
  "department": "研发部",
  "submitted_date": "2026-07-02",
  "items": [
    {
      "item_id": "1",
      "category": "meal",
      "amount": 160,
      "expense_date": "2026-07-01",
      "vendor": "员工餐厅",
      "description": "团队晚餐",
      "receipt_id": "RCP-1001",
      "attendees": 2
    }
  ],
  "notes": ""
}
```

`currency` 不传时默认 `CNY`。

人工审批请求示例：

```json
{
  "expected_version": 1,
  "decision": "approve",
  "comment": "票据已核对"
}
```

## 本地运行

### 构建与离线测试

使用 JDK 17、Maven 3.9 和 Node.js 22.12+。在仓库根目录执行以下命令。JUnit 使用 H2 与模拟模型，无需云端密钥或运行中的 MySQL。

```powershell
mvn test
mvn package
Set-Location frontend
npm ci
npm run build -- --mode demo
Set-Location ..
```

### Windows 本机演示

安装 Ollama 并准备本地聊天模型后，可以用 H2 文件库体验提交与审批。该模式使用内存检查点和 BM25 检索。首次启动默认为空库，可以在员工端新建一张合成申请，切换财务身份后进入审核队列。

```powershell
ollama pull qwen3:4b-instruct-2507-q4_K_M
node scripts/workspace.mjs --h2
```

H2 默认从用户主目录下的 `.m2/repository` 加载。若 Maven 使用自定义仓库，请先设置环境变量 `CLAIMGUARD_MAVEN_REPO` 为该仓库目录。

完整模式需要 MySQL Server 8.0 位于 Windows 默认安装目录，命令行可用 redis-server.exe 和 redis-cli.exe。先停止其他演示实例，再执行以下命令启用独立 MySQL、Redis 和混合检索。

```powershell
ollama pull qwen3-embedding:0.6b
node scripts/workspace.mjs
```

访问 [本机工作台](http://127.0.0.1:5173/)。启动器只监听本机，提供公开的演示账号和预填口令。仅使用合成数据，不要将演示配置部署到公网。结束后执行 `node scripts/workspace.mjs stop`。详见[演示指南](docs/WORKSPACE.md)。

手动启动后端时，首次建号需要配置 `CLAIMGUARD_ACCOUNTS_EMPLOYEE` 等各角色的密码变量，空值会跳过创建，已有账号的密码由账号管理维护。桌面启动器会自动设置各项配置。

### 本机免费推理（推荐）

使用已安装的 Ollama 服务，检查 ollama list 中存在 qwen3:4b-instruct-2507-q4_K_M。该模型与基础版 qwen3:4b 分开存储。服务和应用都只监听本机，使用 8192 上下文，单次最多生成 1024 token，单次审核最多调用模型 5 次。未开启云端回退。

提前创建下文所述 MySQL 数据库，配置 CLAIMGUARD_DB_URL、CLAIMGUARD_DB_USER、CLAIMGUARD_DB_PASSWORD。应用使用已有数据库，Flyway 自动迁移。不要将数据库密码写入仓库。

```powershell
ollama list
mvn package
java -jar target/claimguard-0.1.0-SNAPSHOT.jar --spring.profiles.active=local --server.port=18080
```

独立评测必须另建空库，步骤见 docs/EVALUATION.md。不要在挂载着运行中 MySQL 数据目录的 target 下执行 clean。

### 原有 DashScope 配置（可选，可能收费）


前置条件：JDK 17、Maven、MySQL 8，并创建数据库：

```sql
CREATE DATABASE claimguard CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

配置环境变量（PowerShell 示例）：

```powershell
$env:AI_DASHSCOPE_API_KEY = "你的百炼 API Key"
$env:CLAIMGUARD_DB_URL = "jdbc:mysql://localhost:3306/claimguard?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true"
$env:CLAIMGUARD_DB_USER = "root"
$env:CLAIMGUARD_DB_PASSWORD = "你的密码"
```

构建和运行：

```bash
mvn clean test
mvn spring-boot:run
```

常规测试使用 H2，无须模型服务。运行时指定 local 使用 Ollama，无需密钥。未指定 profile 时保留 DashScope 配置。

### 演示调用顺序

1. 提交报销单 `POST /api/claims`；
2. 触发审核 `POST /api/claims/{claimId}/review`；
3. 若返回 `pending_human_review`，查询 `GET /api/reviews/pending`；
4. 用当前版本号调用 `POST /api/claims/{claimId}/decision`；
5. 查看 `GET /api/claims/{claimId}/audit` 和 `/audit/verify`。

## 测试和评测

执行：

```bash
mvn test
```

测试覆盖：

- 领域模型、12 条制度加载、BM25 检索；
- 10 类规则和 Guardrail；
- 29 条标注报销单的规则基线；
- 幂等重放、幂等键冲突、并发重复提交；
- 人工审批版本冲突和并发审批；
- 审计哈希链正常/篡改；
- ReactAgent 工具调用 + 结构化输出解析（`FakeChatModel`）；
- REST API 全链路（提交、审核、人工审批、审计查询/校验）。

评测报告：

- 规则基线：`route accuracy 29/29`，`issue-set accuracy 29/29`，issue precision / recall / F1 均为 1.0；
- 这是 29 条合成标注样例上的确定性规则基线，不代表真实业务准确率，也不是 LLM 准确率；
- 生成文件：`target/evaluation/rule-baseline.json`；
- 详细说明：[docs/EVALUATION.md](docs/EVALUATION.md)。

## 代码结构

```text
src/main/java/com/claimguard/
  domain/         报销单、规则结果、路由决策、审计等领域模型
  policy/         制度 YAML 加载和 BM25 检索
  rules/          10 类确定性规则和 Guardrail
  agent/          ReactAgent 配置、只读工具、结构化输出解析、审核编排
  persistence/    MyBatis-Plus 实体和 Mapper
  service/        幂等提交、状态迁移、人工审批、审计账本、审核工作流
  web/            REST Controller 和异常处理
src/main/resources/
  db/migration/   Flyway 表结构
  policies/       12 条合成企业制度
  prompts/        Agent 系统提示词
src/test/          JUnit 测试、FakeChatModel、29 条标注样例
docs/              评测记录、演示说明、界面截图
```

## 当前局限

- 本地小模型可能错误升级风险，需区分模型风险码和最终路由。云端模型未验证。
- 默认 DashScope 配置需要 API Key，使用本地模型请显式指定 local。
- 混合检索基于内存中的小型制度集。历史模型评测早于混合检索改造，未重新测量模型准确率。
- Redis 检查点在本机完成了重启读取验证，未测试推理中途自动恢复。
- 使用业务审批状态机实现 HITL，未启用 Agent 级 `HumanInTheLoopHook`。
- 演示账号的初始口令公开，仅用于本机合成数据演示。没有接入企业 SSO、发票验真或支付。
- 可查聊天请求耗时和已上报 Token，按输入单价试算费用。没有真实账单、工具错误率或人工改判率统计。

## 相关文档

- [评测说明](docs/EVALUATION.md)
- [本机演示与验证指南](docs/WORKSPACE.md)

> 所有制度、报销单、员工和收据均为合成数据，不包含真实企业或个人信息。
历史版本在独立 MySQL 8.0.46 规则模式下验证了 53 张合成单的 HTTP 审核与审计校验。原规则集路由匹配 29/29，语义挑战集 12/24，详见 [接口对照评测](docs/EVALUATION.md)。

