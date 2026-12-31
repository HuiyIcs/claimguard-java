# 评测说明

## 流程整体验收（2026-12-30）

[本轮验证日志](evaluation/acceptance.txt) 记录不同环境中的功能验收。使用合成制度、合成账号和合成报销单。mvn test 与 mvn package 分别运行相同的 141 项测试，均无失败、错误和跳过。前端通过类型检查及演示构建。

| 测试环境 | 实际验证的内容 |
| --- | --- |
| JUnit、H2 与 FakeChatModel | 撤回与审批并发只成功一方，审核租约期间禁止撤回，终态拒绝撤回，已撤回单不占票号，消息归属与重复标记，角色移交，技术重试成功及再次失败，普通人工任务不可重试，引用隔离与高风险建议矛盾 |
| 独立 Java、H2、Edge | 模型端点返回预设 HTTP 400。员工撤回重提、财务重试、再次失效后人工通过，7 条审计事件校验成功。停用独立库主管后旧凭证返回 401，新增同部门主管后原任务可见，初审通过后进入财务负责人终审 |
| 桌面 MySQL 8、Redis、Edge | V5 迁移，员工撤回、重提、再次撤回，4 条通知及已读持久化。财务待办移除，管理员缺岗接口拒绝财务访问。验证移动端 390 像素宽度、返回与筛选、跨部门票据对比、账号和模型监控、混合检索 |
| 本地 Ollama + Qwen3 4B Instruct | 真实模型请求与规则结合的样例结果如下。失败场景的可控复现使用独立 HTTP 错误服务，未关闭本机 Ollama |

### 保留的失败样例与复测

- RACE-26123002 的模型解释错误地比较 175 元与 100 元。修复后 RACE-26123003 的 Java 记录显示金额 175.00、门槛 100、需要票据且已填票号。自动通过的审核依据不再发布无语义风险码的自由说明。
- SEM-261230 发生漏判。用途限定北京办公室，描述写全部配发至广州办公室，模型和系统均通过。保留旧记录，新增单据复测，不改写原事件。

| 修复后单号 | 实际模型建议 | 实际系统处理 | 核对点 |
| --- | --- | --- | --- |
| SEM-26123004 | 人工复核 | 人工复核 | Java 命中 recipient_scope_mismatch，模型返回 purpose_conflict |
| MATCH-26123004 | 自动通过 | 自动通过 | 限定和配发均指向北京办公室，未命中去向冲突 |
| BILL-26123004 | 补件 | 补件 | 缺少票号，Java 命中 missing_receipt |

预检结果对模型可见。这三条是功能回归，没有重新执行完整的 29 条真实模型评测。规则离线基线仍为 29/29，问题集合 29/29，TP/FP/FN 为 21/0/0。不能由此推断线上准确率、吞吐量或节省成本。范围核对只识别部分明确表达。站内提醒按当前权限生成，未做大量历史消息下的查询压测。

## 智能审核并发与异常恢复（2026-12-30）

[测试记录](evaluation/review-lease.txt) 使用本机合成数据。mvn test 和 mvn package 分别运行同一组 119 项测试，各自通过。前端通过类型检查和演示构建。

| 场景 | 方法及结果 |
| --- | --- |
| 同单并发 | ClaimApiAgentTest 在第一次 FakeChatModel 调用处暂停。改造前第二个请求返回 200，改造后返回 409。暂停期间调用计数仍为 1，释放后为 2，分别对应一次工具请求与最终回答，真实 ReactAgent 只完成一轮流程 |
| 过期接管 | ClaimServiceTest 使用 H2 将截止时间写成过去。旧令牌在接管前后都无法写回，旧清理操作不能释放新租约。新请求使用新线程，最终只有一个人工任务。未实际终止生产进程 |
| 流程异常 | H2 测试模拟编排异常，确认模型阶段没有外层事务，失败后可以立即重试。独立单据可同时持有各自的租约 |
| 本机 MySQL 8 与 Qwen3 | Flyway 从 V3 升级到 V4。同一演示财务账号的两个会话对 RACE-261230 发起审核。先发的 API 请求运行期间，Edge 中的第二个请求收到 409 和 review_in_progress。刷新后可查看结论，版本由 0 变成 1，待办列表中该单只有一行，提交和路由两条事件验链成功 |

全局监控在联调期间新增 4 次 Qwen3 聊天请求，监控没有按单号关联，不能据此推断单张单据的精确调用次数。未执行多机压测，也未验证超时后能中断本地模型进程。

模型对 175 元办公用品单给出了人工复核建议，理由中错误地关联了客户招待政策。该例保留供后续制度适用性评测。并发验证仅检查请求处理和写回一致性。

## 补件与输入校验（2026-12-30）

使用本机 MySQL 8、Ollama Qwen3 4B Instruct 和 Edge，数据均为合成。以下记录反映单次运行，未重跑历史模型评测，不据此推算模型准确率。

| 单号 | 实际结果 | 处理与验证 |
| --- | --- | --- |
| MAT-261230-01 | 修复前通过 API 提交的 65 元办公用品单未填消费描述，模型仍建议通过，系统自动通过 | 保留历史反例。修复后，空描述请求实测返回 HTTP 400。普通提交、带附件入口、重提均由后端校验，允许 1 至 300 个字符，拒绝纯空白 |
| MAT-261230-02 | 148 元办公用品缺票号，模型和规则都要求补件 | 员工只看到一条票号要求。在 390 像素视口下定位字段并重提，状态回到 received，公开清单清空，3 条审计事件校验通过 |
| MAT-261230-03 | 同类单据上模型要求人工，错误提及住宿晚数等无关信息 | 通过测试财务账号调用人工退回接口。员工只收到公开意见及规则确认的票号要求，已验证字段跳转，保留为待补件样例 |

单独用 FakeChatModel 驱动 ReactAgent，覆盖仅模型建议补业务用途、重复要求、无效字段、人工退回时不发布未确认建议、重提清空等分支。真实模型在上述案例中未独立识别出一项规则未发现的补件要求。两轮 Maven 构建分别运行相同的 115 项测试，均通过。[验证记录](evaluation/materials.txt)

## 重复票据查询对照（2026-12-30）

在独立的 MySQL 8.0.46 测试库中，用 MyBatis StatementHandler 拦截器记录查重读取阶段实际执行的 SELECT 数量。当前报销单 CLM-0013 使用 RCP-9001，每张历史单只有一条明细，只有 LOOKUP-0 与目标票号相同。写入合成单据后清空计数器，读取结束后停止计数。夹具事务回滚后再次查询确认两张业务表均为 0 行。

| 历史单数 | 旧版 SELECT | 新版 SELECT | 旧版返回历史单数 | 新版返回票号与单号对数 |
| ---: | ---: | ---: | ---: | ---: |
| 1 | 2 | 1 | 1 | 1 |
| 1,000 | 1,001 | 1 | 1,000 | 1 |

旧版先读取所有其他报销单，再按单号逐单加载明细。新版一次查找匹配项，跳过当前单和已驳回单。1,000 张历史单时 EXPLAIN 显示明细表使用 idx_cg_item_receipt_claim，主表按单号唯一索引关联。上述计数不含当前单据读取、审核落库、模型请求和页面操作，不能换算成耗时、吞吐量或线上收益。

本轮 mvn test、mvn package 各执行 101 项测试，均通过。ReceiptLookupTest 中的 11 项另在 MySQL 上运行通过，包含票号为空、同单重复、多票批量查询和全部六种状态。H2 下的 ClaimApiTest 验证员工、主管及管理员无法查询跨部门关联单据，财务人员与财务负责人可查。29 条确定性规则基线的路由与问题集合仍各为 29/29。

在默认 H2 环境可用 `mvn -Dtest=ReceiptLookupTest test` 重跑新版。复测 MySQL 时使用独立测试库，设置 CG_RECEIPT_TEST_URL、CG_RECEIPT_TEST_DRIVER（com.mysql.cj.jdbc.Driver）、CG_RECEIPT_TEST_USER 和 CG_RECEIPT_TEST_PASSWORD，执行同一命令。Flyway 会创建或升级表结构。旧版数据来自改造前的实测，见 [日志摘录](evaluation/receipt-lookup.txt)。

浏览器演示在本机创建了一张市场部合成单 DUP-7978985，与研发部合成单 CG-261230-77C68864 共用票号。查重命中后进入人工复核，校验了两条审计事件。财务端在 1440、768、390 像素宽度下均能看到双方明细，附件原图可以打开。模型另外提出类别不符和疑似私人用途，两者均未核实。下表是改造前的联调记录。

## 本机工作台联调（2026-12-30）

本轮在独立 MySQL 8、Redis、Ollama 和本机 Edge 上进行。使用合成单据与模拟票据。功能验证与下文旧版模型效果评测分开记录。没有重新对混合检索版本跑完两组模型评测。

| 检查项 | 结果 |
| --- | --- |
| Maven | test、package 均通过，各执行同一组 89 个测试，失败、错误、跳过均为 0。常规集使用 H2 和测试模型 |
| Vue | vue-tsc 和 Vite demo 构建成功。员工首页、财务首页、账号列表、监控和制度检索在 390、1024、1440 像素下检查文档宽度，无水平溢出 |
| 浏览器实测 | CG-261230-77C68864 从 Windows OCR 点选回填票号与 12,800 元金额，调用本机 Qwen3 审核，经过主管退回、员工补件、再次审核、主管初审及负责人终审。员工看到 approved，原图可解码，7 条审计事件校验通过 |
| 持久化 | 另一张同流程合成单 CG-261230-AB29E1C5 经工作台完整停止、重启后，仍为 approved。校验 7 条事件成功，Redis 返回补件后 :v3 线程的 9 个检查点。未测推理中断后自动续跑 |
| 制度检索 | “住宿每晚上限”实际走混合检索，首条为 POL-HOTEL-001。一次命中不能证明整体质量提升 |
| 模型监控 | 页面读取聊天请求、延迟和已报告用量。用测试单价检查费用计算展示，未产生云端账单 |

复现路径见 [工作台指南](WORKSPACE.md)。浏览器脚本会写入一张合成报销单。常规 JUnit 不依赖真实推理。下面的模型对照数据属于改造前的版本。

## 确定性规则基线

本次可复现评测的对象是**确定性规则基线**，数据集为 29 条带标签的合成报销单（`src/test/resources/data/sample_claims.jsonl`），历史记录为 1 条（`history_claims.jsonl`）。

| 指标 | 结果 |
|---|---|
| 报销单数量 | 29 |
| 路由正确数 `route_accuracy` | 29 / 29 = 1.0 |
| 问题集完全匹配数 `issue_set_accuracy` | 29 / 29 = 1.0 |
| 问题集合计 TP / FP / FN | 21 / 0 / 0 |
| 问题 precision | 1.0 |
| 问题 recall | 1.0 |
| 问题 F1 | 1.0 |

原始报告在 [evaluation/rule-baseline.json](evaluation/rule-baseline.json)。这些字段由 `RuleBaselineEvaluationTest` 计算并写入报告；`issue_set_accuracy` 要求预测的问题 code 集合与标注集合完全一致。

## 这些结果表示什么

- 10 类确定性规则 + 制度配置在这 29 条合成样例上完整复现了预期路由和问题集合；
- 规则层不依赖模型，结果稳定，可作为后续 LLM 复核的基线；
- 这组数据同时用于规则单元测试，29 条样例在测试运行时逐条校验。

## 这些结果不表示什么

- **不是真实业务准确率**。制度和报销单都是合成数据，29 条样例由本项目设计；
- **不是 LLM 准确率**。这次评测没有调用通义千问；
- 不能推导线上误拒率、人工改判率、处理时长、QPS 或成本；
- 规则基线达到 100% 说明规则与样例标签一致，不代表规则能覆盖所有真实费用场景。

## Agent 验证到了哪一步

当前环境没有可用的 `AI_DASHSCOPE_API_KEY`，所以没有执行真实 DashScope 调用。已经验证的是**框架闭环和工程链路**：

- `ReactAgentReviewerTest` 使用 `FakeChatModel` 驱动真实的 Spring AI Alibaba `ReactAgent`；
- 假模型第一次返回 `get_claim` 工具调用，框架执行工具回调并把 `ToolResponseMessage` 回传给模型；
- 假模型第二次返回结构化 JSON，`AgentResponseParser` 解析为 `ReviewRecommendation`；
- `ClaimApiAgentTest` 通过 REST 提交和审核，完成了 **API → ReactAgent → 工具读取 H2 → 结构化输出 → Guardrail → 状态落库** 的完整路径，并得到 `decision_source = model_confirmed`；
- `AgentResponseParserTest` 覆盖未知 `policy_id`、非法 action、非法 confidence 和代码块包裹的 JSON。

这证明了工具调用、异常兜底、结构化输出解析和上下文的接线正确，**不证明真实模型的判断质量**。

## 云端评测计划（可选，未执行）

建议在配置好通义千问 Key 后，用同一组 29 条样例走真实 API：

1. 启动 MySQL 和 ClaimGuard，确保 `claimguard.agent.enabled=true`；
2. 先写入 `history_claims.jsonl`，再逐条提交 `sample_claims.jsonl`；
3. 调用 `POST /api/claims/{claimId}/review`，记录返回的 `decision.action`、`findings` 和 `decision_source`；
4. 继续对比 `expected_route` 和 `expected_issue_codes`；
5. 额外记录耗时、输入/输出 token、结构化输出解析失败率、工具调用失败率和人工改判率。

真实 LLM 评测结果应和规则基线分开报告，不能把模型的输出回填成规则评测结果。

## 测试运行

```bash
mvn test
```

当前共 **141 个 JUnit 测试通过**。测试类包括：

- `RuleEngineTest`：10 类制度规则、限定使用单位与配发对象检查、29 条标注样例；
- `ReviewEvidenceTest`：按轮隔离制度证据，排除类别不符与未提供的条款；
- `GuardrailEngineTest`：模型只能升级、不能降低规则路由；
- `ClaimReviewOrchestratorTest`：硬驳回短路、Agent 异常 fail-closed；
- `ReactAgentReviewerTest`：ReactAgent 工具调用闭环；
- `AgentResponseParserTest`：结构化输出和引用校验；
- `ClaimServiceTest`：幂等、并发、人工审批、审计篡改检测；
- `ClaimApiTest`：规则模式下的 REST API 全链路；
- `ClaimApiAgentTest`：带假模型的 Agent API 全链路；
- `RuleBaselineEvaluationTest`：生成规则基线报告。

### 语义风险输出回归

模型可通过 riskCodes 返回 category_mismatch、personal_use_suspected、purpose_conflict。解析层要求非空理由，去重后以 details.source=model 标识，强制人工复核。评测时应单列模型风险，避免混入规则问题集。AgentResponseParserTest 用预设输出验证风险与通过建议冲突、冒用规则码、缺失理由三个场景，仅验证后端处理行为，本地模型结果另见下文。

## MySQL 接口对照评测

独立 MySQL Community Server 8.0.46，Flyway V1，Spring Boot 随机端口，真实 HTTP，Agent 关闭。写入 1 张历史单后逐单提交，审核并校验审计链，未调用模型。另对 CLM-0006 人工通过，旧版本重放返回 409，再次验链成功。测试不会清库。原有并发测试仍使用 H2。

| 合成集 | 路由匹配 | 问题集匹配 | 结论 |
|---|---:|---:|---|
| 原规则集 | 29/29 | 29/29 | 其中 2 单硬驳回 |
| 语义挑战集 | 12/24 | 12/24 | 12 张正常单通过，12 张应转人工的单均被放行 |

[逐单结果](evaluation/mysql-rules.jsonl) · [汇总](evaluation/mysql-rules-summary.json)

semantic_claims.jsonl 为人工设计的合成挑战集。每组 4 对，分别覆盖疑似私人用途、类别与描述不符、业务目的矛盾。每对仅改变描述和唯一单据、票据标识。标签表示需要核实的疑点，不能判定欺诈。类别固定为办公用品，样本小且刻意覆盖规则盲区，不可外推真实漏报率。29 条旧样例保持独立，不能混算。规则基线仅使用固定历史，API 会看见已提交单据，本次逐单验证两种方式结果一致。

### 重跑

使用独立空库名 claimguard_eval 或 claimguard_eval_ 加字母数字后缀。提前设置 CLAIMGUARD_DB_USER 和 CLAIMGUARD_DB_PASSWORD，每次换新库。默认 Maven 测试不执行此 IT。

```powershell
$env:CLAIMGUARD_DB_URL = "jdbc:mysql://127.0.0.1:3306/claimguard_eval?serverTimezone=Asia/Shanghai"
$env:CG_LIVE = "false"
$env:AI_DASHSCOPE_API_KEY = "offline-test" # 只在独立离线会话使用
mvn "-Dtest=ReviewEvaluationIT" test
```

DashScope 云端运行请在另一会话中配置真实 Key、新空库 URL 和账号，设置 CG_LIVE=true 后执行相同 Maven 命令。会把合成报销内容发送给模型服务并可能产生费用。首单未能通过解析即停止，之后按文件顺序处理。尚未实测在线模式。

target/evaluation 下生成逐单 JSONL 及 summary.json。review_ms 为审核接口耗时，observed_token_pairs 记录可观测的输入和输出 token，空数组或 null 不能当成零消耗。parser_failures / parser_attempts 只覆盖到达应用解析器的输出，分母为零时无定义。missing_parser 是非硬驳回且未进入解析器的数量，关闭模型时属预期行为。离线模式所有模型字段均不适用。在线时逐单检查 decision.model_action、decision.action 与 findings.details.source，避免把异常兜底转人工当成模型命中。SEM 的 model_risk_hits 要求模型风险集合完全匹配，false_alerts 统计正常对照中有模型风险码的单数。added_correct 和 lost_correct 只衡量最终路由相对规则的变化。

## 本地 Qwen3 4B Instruct 实测

本机 RTX 4070 Laptop，Ollama 0.40.25，模型 qwen3:4b-instruct-2507-q4_K_M（摘要前缀 0edcdef34593），温度 0，8192 上下文。Spring AI Alibaba ReactAgent 通过 Spring AI Ollama 调用本地模型。独立 MySQL 8.0.46、真实 HTTP、单线程逐单执行。模型仅接收业务单据和规则预检结果，不提供标注。基础版 qwen3:4b 在两次首单尝试中均耗尽 1024 个生成 token，未得到有效 JSON，这两次调试不计入下表。

| 合成样例 | 规则路由匹配 | 加入模型后的最终路由匹配 |
|---|---:|---:|
| 规则回归 | 29/29 | 22/29 |
| 语义挑战 | 12/24 | 20/24 |

原规则集额外转人工 7 张。CLM-0001 两人共 160 元，模型把总额与人均上限比较，导致误报。语义组 12 张风险单中 9 张转人工，6 张包含预期模型风险码，仅 2 张模型风险码集合完全一致。12 张正常对照中 1 张出现模型风险码。不能以转人工代替风险识别，也不能推算生产收益。

2 张硬驳回未调用模型。其余 51 张解析状态 {'ok': 51}，审核 HTTP 耗时均值 4648 ms，中位数 4426 ms，P95（最近秩）5899 ms。观测到 106 次模型响应，共输入 177440、输出 15024 token。调用过各工具的单数 {'getClaim': 51, 'calculateTotals': 51, 'searchPolicy': 51}。工具记录为方法调用，不代表引用正确。单轮、小样本、合成对照，未经独立盲测。

[逐单结果](evaluation/local-qwen3.jsonl) · [路由统计](evaluation/local-qwen3-routes.json) · [耗时及风险统计](evaluation/local-qwen3-summary.json)

复现前按上文设置专用空库及账号，确认本机 Ollama 有对应模型。PowerShell 执行以下命令，无需 DashScope 凭证。CG_LIVE 在此表示启用真实推理，本地调用由 local profile 指定。运行后保留 target/evaluation 下的记录。

```powershell
$env:SPRING_PROFILES_ACTIVE = "local"
$env:CG_LIVE = "true"
mvn "-Dtest=ReviewEvaluationIT" test
```
