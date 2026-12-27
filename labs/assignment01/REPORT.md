> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业 1：基于 AI 提示词的 E-BookStore OpenAPI 规范设计实现报告

## 1. 作业目标与完成范围

本作业依据《应用系统体系架构—作业 1》的要求，以已有 E-BookStore 项目为业务背景，通过设计 System Prompt 和 User Prompt，使用 AI 辅助生成 JSON 格式的 OpenAPI 3.0 接口文档。规范需要覆盖书目分页查询、分类过滤、单本图书详情、新增图书和库存更新，并说明请求参数、请求体、成功响应及错误响应。

当前核心成果是 [openapi.json](./openapi.json)，其版本为 OpenAPI 3.0.3，描述了 3 条资源路径上的 4 个操作。提示词、真实对话记录、Few-Shot 示例和多轮复核方案保存在 [PROMPTS.md](./PROMPTS.md)，五项评分要求的对应证据保存在 [评分标准完成情况.md](./评分标准完成情况.md)。本报告进一步说明这些成果的设计依据、具体结构和验证情况。

需要首先明确交付物的性质：`openapi.json` 是满足本次作业要求的**目标接口契约**。它参考了 `iteration3` 的真实字段、数据库结构和服务校验，同时补充了分页、分类过滤、统一复数路径、独立库存更新等目标能力。`info.description` 已直接声明这一点。因此，阅读本报告时应区分“规范已经定义”与“后端已经实现”两种状态。

本次报告编写过程中重新阅读了作业 PDF、现有 JSON、提示词记录和相关项目源码，并执行了静态校验；没有通过运行后端来证明目标接口可访问，也没有改写原有接口或历史对话记录。

## 2. 作业要求分析

### 2.1 功能与交付要求

作业要求可以拆分为以下任务：

| 要求 | 对应成果 | 说明 |
|---|---|---|
| 明确 AI 的角色和任务 | System Prompt | 指定 RESTful API 架构师与 OpenAPI 审校员角色，限定业务范围 |
| 给出具体用户任务 | User Prompt | 保留用户原始任务及既有工程位置 |
| 输出 OpenAPI 3.0 JSON | `openapi.json` | 根版本固定为 `3.0.3`，文件本身为纯 JSON |
| 获取书目列表，支持分页与分类 | `GET /api/books` | 定义 `page`、`size`、`category` 和分页结果结构 |
| 查询单本图书 | `GET /api/books/{bookId}` | 定义正整数主键和 404 响应 |
| 添加新书 | `POST /api/books` | 定义创建请求、201 响应与 `Location` 响应头 |
| 更新库存 | `PATCH /api/books/{bookId}/stock` | 使用只包含 `stock` 的局部更新请求 |
| 验证输出确定性 | Few-Shot 与两轮复核方案 | 固定结构、字段约束和语义比较标准 |

虽然作业背景使用了“增删改查”的表述，其明确列出的功能为上述四个操作。当前规范按这一清单设计，没有额外加入删除图书、购物车、订单或用户管理接口。

作业 PDF 另有 DOCX 模板、对话截图和提交命名要求。已有对话记录表明，原始执行任务明确将 AI 交付范围限定为 JSON、真实提示词与对话记录、评分说明，不要求生成 DOCX 或截图。本报告说明技术成果及其验证，不据此认定所有形式提交要求已经完成。

### 2.2 实现流程

本作业采用的工作路径可以概括为：

```text
阅读作业要求与评分标准
        ↓
核对 iteration3 的控制器、DTO、实体、服务与数据库
        ↓
区分可以沿用的业务约束与需要设计的目标能力
        ↓
组织角色、输出格式、接口范围、示例和复核规则
        ↓
生成 OpenAPI 3.0.3 JSON
        ↓
检查 JSON、引用、操作覆盖、参数边界与示例一致性
        ↓
保留真实对话记录，整理评分依据与实现报告
```

这条流程使接口设计能够同时回应题目要求和已有项目事实，避免只凭“电子书城”这一业务名称推测数据结构。

## 3. 既有工程分析与设计依据

### 3.1 工程技术背景

`iteration3` 是一个前后端分离的电子书城工程。与本次图书接口设计相关的技术包括：

| 层次 | 工程配置 | 本作业用途 |
|---|---|---|
| 前端 | React 18、Vite 5、Ant Design 5 | 核对已有调用路径与数据消费方式 |
| 后端 | Java 17、Spring Boot 3.2.4、Spring Web | 核对 REST 控制器、请求和响应 DTO |
| 数据访问 | Spring Data JPA | 核对图书查询与保存方式 |
| 数据库 | MySQL，SQL 脚本使用 `utf8mb4` | 核对列类型、长度、可空性和初始示例数据 |

上述版本依据工程的 `pom.xml` 与 `package.json`，用于描述本地项目配置。它们不是本次新引入的依赖。

默认服务端口来自 `application.properties` 中的 `server.port=${SERVER_PORT:8080}`，因此目标契约的 `servers` 使用 `http://localhost:8080`。该地址表达本地服务基址，不表示目标接口已在该地址部署。

### 3.2 主要源码依据

以下路径均相对于 `assignment1/iteration3`：

| 文件 | 获取的信息 |
|---|---|
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/entity/Book.java` | 图书实体字段、主键类型与自增策略 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/dto/BookRequest.java` | 新增和整体更新请求的九个业务字段 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/dto/BookResponse.java` | 对外图书对象的十个字段 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/service/impl/BookServiceImpl.java` | 必填检查、非负数检查、书名与作者去空格 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/BookController.java` | 当前路径、HTTP 方法和响应行为 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/repository/BookRepository.java` | 当前全量列表查询及按 ID 排序行为 |
| `bookstore-backend/src/main/java/org/sjtu/se/bookstore/dto/ApiResponse.java` | 已有 `success/message/data` 包装结构 |
| `database/bookstore.sql` | 数据库列约束、金额精度和示例图书 |
| `bookstore-frontend/src/services/bookService.js` | 前端当前实际使用的图书接口 |

`BookResponse.from(Book)` 将实体转换成对外 DTO。因此，目标 `Book` Schema 采用这十个对外字段，没有把实体中的 `cartItems`、`orderItems` 关联集合放入图书响应。

### 3.3 当前实现与目标契约的差异

| 能力 | iteration3 当前实现 | 本次目标契约 |
|---|---|---|
| 列表 | `GET /api/v1/books`，返回 `List<BookResponse>` | `GET /api/books`，返回统一包装的分页结果 |
| 分页、分类 | 控制器未接收对应参数；服务调用全量查询 | 定义 `page/size/category` 的含义和范围 |
| 详情 | `GET /api/v1/book/{id}` | `GET /api/books/{bookId}` |
| 新增 | `POST /api/v1/admin/books`，直接返回图书 DTO，默认 200 | `POST /api/books`，返回 201、`Location` 和统一包装 |
| 库存修改 | `PUT /api/v1/admin/books/{id}`，使用完整 `BookRequest` | `PATCH /api/books/{bookId}/stock`，只提交库存 |
| 不存在的详情 | HTTP 404，空响应体 | HTTP 404，统一 `ErrorResponse` |
| 参数错误 | 控制器局部捕获 `IllegalArgumentException`，返回 400 和 `ApiResponse` | 统一声明错误码、字段详情与跟踪标识 |

当前 `BookRepository.findAllBooks()` 的 JPQL 是 `select b from Book b order by b.id`，说明现有列表按主键排序，但并没有实现目标分页和分类筛选。目标 JSON 也没有明确承诺列表排序规则；不能把仓库中的排序自动当作新契约的保证。

## 4. 提示词设计

### 4.1 System Prompt 的职责划分

记录文件给出的 System Prompt 将角色定义为“资深 RESTful API 架构师和 OpenAPI 3.0 规范审校员”。这一角色设定同时强调资源设计与规范检查两个方面。

提示词包含十二条约束，可以按作用归纳为五组：

| 约束组 | 具体内容 | 解决的问题 |
|---|---|---|
| 输出格式 | 只输出完整 JSON；指定 OpenAPI 3.0.3；禁止 YAML、围栏、注释和前后解释 | 避免结果不能直接作为 JSON 文件解析 |
| 业务范围 | 固定四个操作及其路径、分页规则和库存语义 | 减少接口遗漏、路径漂移和无关功能扩展 |
| 数据依据 | 明确十个字段、必填项、长度和数值约束 | 避免生成与既有数据库不符的字段 |
| 响应与复用 | 统一成功结构、错误结构，使用 components 和 `$ref` | 保持跨接口一致性，减少重复定义 |
| 真实性与复核 | 标注目标契约性质，不推测 ISBN 唯一性或鉴权机制，输出前检查两遍 | 防止把设计内容写成已经实现的事实 |

其中，固定根字段顺序与路径顺序有助于人工比较版本，但 JSON 对象成员顺序本身不承担业务语义。

### 4.2 User Prompt 的作用

`PROMPTS.md` 保留了用户原始任务，主要信息包括：阅读作业 PDF、全面覆盖作业要求和评分标准、参考 `assignment1/iteration3`、生成 JSON 与真实对话记录，并将交付物放在 `assignment1` 下。

System Prompt 提供稳定的生成约束，User Prompt 提供具体项目上下文和交付边界。完整文本以原记录为准，本报告不重写历史消息，也不将本次复核过程添加成过去已经发生的对话。

### 4.3 Few-Shot 示例

记录中包含三个针对关键决策的输入与正确输出片段：

| 示例输入 | 约束的输出行为 | 对应设计点 |
|---|---|---|
| “列表接口需要分类筛选和分页。” | 在 `GET /api/books` 下使用 `page/size/category` 查询参数 | 使用集合筛选，不另建分类动作路径 |
| “更新 id=4 的库存为 120。” | 使用 PATCH，路径指向库存，请求为 `{"stock":120}` | 明确局部更新与库存绝对值语义 |
| “找不到图书。” | 返回 404，引用 `ErrorResponse`，使用 `BOOK_NOT_FOUND` | 保持 HTTP 状态与业务错误一致 |

这些示例约束的是容易出现分歧的设计选择，而不是要求模型机械复制一份完整接口文档。

### 4.4 多轮复核与确定性的含义

记录中的两轮复核方案分别用于：

1. 检查版本、四个操作、分页和分类参数、错误响应与所有引用，发现问题后修正。
2. 在相同输入下重新生成，并比较路径、方法、`operationId`、参数默认值、边界、必填字段和状态码。

确定性的判断对象是接口结构与业务语义，不要求缩进、换行或对象字段顺序逐字一致。固定示例数据和禁止随机扩展可以减少变化，但提示词本身不能保证生成结果在所有运行中完全相同。

原记录明确将两条复核 Prompt 标为“复核方案”，没有提供两份独立生成结果或模型采样参数。因此，能确认的是已经给出 Few-Shot 和可操作的多轮验证逻辑，不能据此声称已经完成重复生成实验或测得一致率。

## 5. OpenAPI 文档组织

### 5.1 根对象

`openapi.json` 的根对象依次包含：

| 字段 | 当前内容 | 用途 |
|---|---|---|
| `openapi` | `3.0.3` | 指定规范版本 |
| `info` | 标题、目标契约说明、版本 `1.0.0` | 描述 API 与真实性边界 |
| `servers` | `http://localhost:8080` | 声明本地服务基址 |
| `tags` | `Books` | 将四个操作归入图书管理分组 |
| `paths` | 三条资源路径 | 定义方法、参数、请求体和响应 |
| `components` | parameters、responses、schemas | 集中管理可复用定义 |

`openapi` 表示规范版本，`info.version` 表示这份业务接口文档的版本，二者用途不同。

### 5.2 components 复用结构

当前文档包含 1 个公共参数、3 个公共响应和 10 个 Schema：

| 类别 | 名称 | 作用 |
|---|---|---|
| 参数 | `BookId` | 详情和库存接口共用的路径参数 |
| 响应 | `BadRequest` | 400 响应 |
| 响应 | `NotFound` | 404 响应 |
| 响应 | `InternalServerError` | 500 响应 |
| Schema | `Book` | 对外图书对象 |
| Schema | `BookCreateRequest` | 新增请求 |
| Schema | `StockUpdateRequest` | 库存更新请求 |
| Schema | `BookPage` | 分页数据 |
| Schema | `BookPageResponse` | 分页成功响应 |
| Schema | `BookSingleResponse` | 单本图书成功响应 |
| Schema | `StockUpdateResult` | 库存更新结果 |
| Schema | `StockUpdateResponse` | 库存更新成功响应 |
| Schema | `ValidationError` | 字段级错误详情 |
| Schema | `ErrorResponse` | 统一错误响应体 |

例如，详情成功响应通过 `BookSingleResponse` 引用 `Book`，分页成功响应通过 `BookPageResponse` 引用 `BookPage`，再由 `content.items` 引用 `Book`。这样修改图书字段时，只需维护公共 `Book` 定义。

文档共有 26 处 `$ref`，指向 14 个不同的本地目标。查询参数直接写在列表操作下，只有 `BookId` 被提取成公共参数；没有为了复用而额外增加组件层次。

## 6. 数据模型与字段约束

### 6.1 Book 字段设计

| 字段 | OpenAPI 类型 | 必填与可空性 | 约束及来源 |
|---|---|---|---|
| `id` | integer / int64 | 响应必填 | `minimum: 1`、`readOnly: true`；对应自增 BIGINT 主键 |
| `title` | string | 必填，不可为 null | `minLength: 1`、`maxLength: 255` |
| `author` | string | 必填，不可为 null | `minLength: 1`、`maxLength: 255` |
| `isbn` | string | 可省略，可为 null | `maxLength: 64` |
| `price` | number / double | 必填，不可为 null | `minimum: 0`、`multipleOf: 0.01` |
| `cover` | string | 可省略，可为 null | `maxLength: 512`，允许 URL 或站内路径 |
| `category` | string | 可省略，可为 null | `maxLength: 128` |
| `publisher` | string | 可省略，可为 null | `maxLength: 255` |
| `stock` | integer / int32 | 必填，不可为 null | `minimum: 0` |
| `description` | string | 可省略，可为 null | 对应数据库 TEXT，规范未设置长度上限 |

这里的“可省略”和“可为 null”由不同属性表达：前者取决于字段是否出现在 `required` 中，后者由 OpenAPI 3.0 的 `nullable: true` 表达。例如 `isbn` 同时允许不提交与显式提交 null。

`Book` 设置 `additionalProperties: false`，将响应中的字段范围固定为这十项。其示例使用了数据库中已有的图书名称、分类、ISBN 和封面路径，例如《深入理解计算机系统》和《三体》。示例用于说明报文形状，不代表运行时数据库快照。

### 6.2 新增请求与响应分离

`BookCreateRequest` 包含除 `id` 外的九个业务字段，必填项是：

```json
["title", "author", "price", "stock"]
```

主键由数据库生成，因此创建请求不声明 `id`。结合 `additionalProperties: false`，提交 `id` 或其他未定义字段会违反目标 Schema。

请求字段的类型、长度、可空性和非负数约束与 `Book` 对应字段一致。独立请求模型使“客户端可填写的数据”和“服务端返回的数据”有明确边界，也便于以后分别演进。

### 6.3 金额精度与已有服务校验

现有 Java 模型使用 `BigDecimal`，数据库使用 `DECIMAL(10,2)`。目标 JSON 使用 `number` 表达价格，并通过 `multipleOf: 0.01` 声明以分为精度单位的约束；`format: double` 是格式标注，不意味着应当把后端金额计算改成二进制浮点数。

`BookServiceImpl.applyRequest()` 还会调用 `StringUtils.hasText()` 检查书名和作者，并对通过检查的值执行 `trim()`。目标 Schema 的 `minLength: 1` 能拒绝空字符串，但不能拒绝只含空格的字符串，也没有描述去空格后的返回行为。因此，当前规范继承了主要业务约束，但不能说已经逐项编码了服务中的全部校验。

数据库没有为 ISBN 建立唯一索引，原服务也没有对应唯一性检查，因此规范没有添加“ISBN 必须唯一”的承诺，也没有定义由 ISBN 重复触发的 409 响应。

## 7. 四个接口的具体设计

### 7.1 接口总览

| 方法与路径 | operationId | 成功状态 | 错误状态 |
|---|---|---|---|
| `GET /api/books` | `listBooks` | 200 | 400、500 |
| `POST /api/books` | `createBook` | 201 | 400、500 |
| `GET /api/books/{bookId}` | `getBookById` | 200 | 400、404、500 |
| `PATCH /api/books/{bookId}/stock` | `updateBookStock` | 200 | 400、404、500 |

四个操作都包含 `tags`、`summary`、唯一的 `operationId` 和 `responses`。需要接收路径参数或请求体的操作另外定义对应内容。

路径使用复数名词，读取和创建由 HTTP 方法区分。`operationId` 中可以使用动作词，因为它是操作标识，不是资源路径。

### 7.2 分页与分类查询

接口为 `GET /api/books`，三个参数均位于 query，且均可省略：

| 参数 | 类型 | 默认值 | 约束 | 语义 |
|---|---|---|---|---|
| `page` | integer / int32 | 0 | 不小于 0 | 从第 0 页开始 |
| `size` | integer / int32 | 20 | 1 至 100 | 每页记录数量 |
| `category` | string | 无 | 长度 1 至 128 | 分类精确匹配；省略时不筛选分类 |

目标请求示例：

```http
GET /api/books?page=0&size=20&category=计算机科学 HTTP/1.1
Host: localhost:8080
```

上例为便于阅读保留中文，客户端实际拼接 URL 时应进行查询参数编码。

成功响应引用 `BookPageResponse`，其 `data` 是 `BookPage`：

| 字段 | 类型 | 含义 |
|---|---|---|
| `content` | Book 数组 | 当前页图书 |
| `page` | integer / int32 | 当前页码 |
| `size` | integer / int32 | 分页大小 |
| `totalElements` | integer / int64 | 查询条件下的总记录数 |
| `totalPages` | integer / int32 | 总页数 |
| `first` | boolean | 是否为首页 |
| `last` | boolean | 是否为末页 |

这七项全部为必填。列表没有匹配数据时仍返回 200，`content` 为空数组；集合为空与指定图书不存在采用不同的 HTTP 语义。

分页结果应针对筛选后的集合计算，前端据此展示页码和翻页状态。但当前 JSON 没有进一步定义越界页、空集合时 `first/last` 的取值规则，也没有固定排序方式；这些属于后续实现前可以补充的细节。

### 7.3 单本图书详情

接口为 `GET /api/books/{bookId}`。参数引用公共 `BookId`：

```json
{
  "name": "bookId",
  "in": "path",
  "required": true,
  "schema": {
    "type": "integer",
    "format": "int64",
    "minimum": 1
  }
}
```

存在时返回 200 和 `BookSingleResponse`，其中 `data` 为完整 `Book`；参数不合法时声明 400；正整数主键没有对应图书时声明 404；服务器内部错误声明 500。

与原控制器空体 404 相比，目标规范要求返回结构化错误，使调用方能够读取 `BOOK_NOT_FOUND` 和可读提示。

### 7.4 新增图书

接口为 `POST /api/books`。请求体必填，只接受 `application/json`，Schema 为 `BookCreateRequest`。

规范自带请求示例：

```json
{
  "title": "领域驱动设计",
  "author": "Eric Evans",
  "isbn": "9787115376756",
  "price": 98.0,
  "cover": "/images/领域驱动设计.jpg",
  "category": "计算机科学",
  "publisher": "人民邮电出版社",
  "stock": 50,
  "description": "领域驱动设计经典著作。"
}
```

成功响应为 201，响应体引用 `BookSingleResponse`，并声明 `Location` 响应头，其示例为 `/api/books/6`。调用方可以根据资源地址继续读取新建图书。

创建操作明确区分“请求已成功创建资源”和普通查询成功。400 表示请求参数或请求体不合法，500 表示服务器内部错误。当前 201 响应定义了 Schema 和响应头示例，没有额外给出完整响应体 example。

### 7.5 库存局部更新

接口为 `PATCH /api/books/{bookId}/stock`，使用与详情相同的 `BookId` 参数。请求体仅允许一个字段：

```json
{
  "stock": 120
}
```

`StockUpdateRequest` 要求 `stock` 存在、为非负整数，且通过 `additionalProperties: false` 拒绝夹带书名、价格等字段。

这里的 `120` 表示更新后的库存绝对值，不是增加 120 件。这样同一报文重复应用时，库存设置语义保持一致；实际实现仍需考虑并发写入与订单扣库存之间的协调。

规范自带成功响应为：

```json
{
  "success": true,
  "message": "库存更新成功",
  "data": {
    "bookId": 4,
    "stock": 120
  }
}
```

`data` 引用 `StockUpdateResult`，只要求返回 `bookId` 和 `stock`。负数、缺失或错误类型对应 400，目标图书不存在对应 404，内部错误对应 500。

## 8. 统一响应与错误处理设计

### 8.1 成功响应

三个成功响应 Schema 都使用以下外层结构：

```text
success: true
message: string
data: 当前操作对应的数据
```

`success` 使用 `enum: [true]`，三个字段全部必填，且不允许额外字段。`data` 分别指向分页对象、图书对象或库存结果对象，避免将不同结果统一成缺乏约束的任意对象。

这一结构参考了既有 `ApiResponse<T>`，但现有图书查询和新增接口实际仍直接返回 DTO，不能将目标统一包装描述为所有旧接口的既有行为。

### 8.2 错误响应

所有公共错误响应都引用 `ErrorResponse`：

| 字段 | 类型 | 必填 | 用途 |
|---|---|---|---|
| `success` | boolean，固定为 false | 是 | 区分失败结果 |
| `code` | string | 是 | 供客户端判断错误类别 |
| `message` | string | 是 | 提供可读提示 |
| `details` | ValidationError 数组 | 是 | 描述具体字段问题，可为空数组 |
| `traceId` | string | 是 | 供服务端定位请求 |

每个 `ValidationError` 必须包含 `field` 和 `reason`。错误对象及字段错误对象均设置 `additionalProperties: false`。

| HTTP 状态 | 公共响应 | 示例 code | 示例场景 |
|---|---|---|---|
| 400 | `BadRequest` | `INVALID_ARGUMENT` | 库存为负数、参数不合法 |
| 404 | `NotFound` | `BOOK_NOT_FOUND` | 指定图书不存在 |
| 500 | `InternalServerError` | `INTERNAL_ERROR` | 内部错误 |

例如，400 响应的内置示例为：

```json
{
  "success": false,
  "code": "INVALID_ARGUMENT",
  "message": "库存不能为负数",
  "details": [
    {
      "field": "stock",
      "reason": "must be greater than or equal to 0"
    }
  ],
  "traceId": "9f4b7d2a1c3e"
}
```

错误码和 `traceId` 的具体值是规范中的示例。`code` 没有使用 enum 限制取值，`message`、`traceId` 也没有设置 `minLength`；因此，当前 Schema 要求这些字段出现且类型正确，并没有编码全部非空与错误码映射规则。真正的跟踪标识生成和日志关联仍需要由后端实现。

## 9. 静态验证方法与结果

本节记录本次编写报告时重新执行的检查，不将历史说明中的结论直接当作新的测试结果。

### 9.1 JSON、引用与接口覆盖检查

通过 Python 读取 UTF-8 文件并解析 JSON，额外检查重复对象键，然后递归遍历 `$ref`，按本地 JSON Pointer 查找目标。同时断言版本、操作集合、唯一 `operationId`、分页参数、请求约束、成功状态和错误状态。

| 检查项目 | 本次结果 |
|---|---|
| JSON 语法与重复键 | 通过；文件可解析，未发现重复键 |
| OpenAPI 版本 | `3.0.3` |
| 根字段顺序 | 与记录的提示词约定一致 |
| 路径与操作 | 3 条路径、4 个操作，集合与要求一致 |
| operationId | 4 个标识互不重复 |
| 本地引用 | 26 处引用、14 个不同目标，全部可解析 |
| 公共定义 | 10 个 Schema、1 个公共参数、3 个公共响应 |
| 查询参数 | `page/size/category` 存在，位置、默认值与范围符合设计 |
| 路径参数 | 必填、位于 path、正整数下界存在 |
| 写请求 | 必填，仅接受 JSON；新增和库存请求禁止未知字段 |
| 状态码 | 与接口总览表一致；创建成功含 `Location` 定义 |
| 关键字段集合 | Book 十个字段、分页七个字段、错误五个字段均符合设计 |

### 9.2 JSON 示例一致性

使用本机已有的 `jsonschema`，对 `application/json` 下的 8 个完整请求或响应示例执行校验：

| 示例来源 | 数量 | 结果 |
|---|---|---|
| 列表 200 响应 | 1 | 通过 |
| 新增请求 | 1 | 通过 |
| 详情 200 响应 | 1 | 通过 |
| 库存请求与 200 响应 | 2 | 通过 |
| 公共 400、404、500 响应 | 3 | 通过 |
| 合计 | 8 | 全部通过 |

OpenAPI 3.0 的 Schema 与通用 JSON Schema 并不完全相同。此次检查先将 `nullable: true` 转换成包含 null 的类型集合，再使用 Draft 4 校验器检查这些示例；引用在包含 components 的同一校验根中解析。JSON 中的小数使用 Python `Decimal` 读取，避免二进制浮点误差干扰 `multipleOf: 0.01` 的判断。

这属于针对当前 Schema 所用关键字的示例一致性检查，不等同于完整 OpenAPI 元规范校验，也没有测试真实 HTTP 行为。

### 9.3 边界与反例检查

另外构造了 14 个请求对象检查当前 Schema 的实际接受范围。基准新增请求为 `title="测试图书"`、`author="测试作者"`、`price=19.99`、`stock=10`，各用例独立修改对应字段。

| 用例 | 当前 Schema 结果 | 本次断言结果 |
|---|---|---|
| 仅提交四个必填新增字段 | 接受 | 符合预期 |
| 新增时提交 `isbn: null` | 接受 | 符合预期 |
| 新增时缺少 title | 拒绝 | 符合预期 |
| 新增时 title 为空字符串 | 拒绝 | 符合预期 |
| 新增时 price 为负数 | 拒绝 | 符合预期 |
| 新增时 price 为 1.001 | 拒绝 | 符合预期 |
| 新增时 title 长度为 256 | 拒绝 | 符合预期 |
| 新增时额外提交 id | 拒绝 | 符合预期 |
| 库存设置为 0 | 接受 | 符合预期 |
| 库存请求缺少 stock | 拒绝 | 符合预期 |
| 库存为 -1 | 拒绝 | 符合预期 |
| 库存为字符串 `"120"` | 拒绝 | 符合预期 |
| 库存请求额外提交 title | 拒绝 | 符合预期 |
| 新增时 title 仅为三个空格 | 接受 | 确认了与原服务校验的差异 |

十四个用例均得到预期的 Schema 行为。其中最后一个是为了确认约束缺口，不表示纯空白书名符合业务要求。上述“接受/拒绝”均为本地结构验证结果，不是服务器实际响应。

### 9.4 可复现的基础自检

在仓库根目录运行下列 Python 代码，可复现版本、操作与本地引用检查。代码只使用标准库；它是基础检查片段，不包含前述全部示例和边界检查。

```python
import json
from pathlib import Path

def unique_object(pairs):
    result = {}
    for key, value in pairs:
        assert key not in result, f"重复键：{key}"
        result[key] = value
    return result

spec = json.loads(
    Path("assignment1/openapi.json").read_text(encoding="utf-8"),
    object_pairs_hook=unique_object,
)
assert spec["openapi"] == "3.0.3"

http_methods = {"get", "post", "put", "patch", "delete", "head", "options", "trace"}
operations = {
    (method, path)
    for path, item in spec["paths"].items()
    for method in item
    if method in http_methods
}
assert operations == {
    ("get", "/api/books"),
    ("post", "/api/books"),
    ("get", "/api/books/{bookId}"),
    ("patch", "/api/books/{bookId}/stock"),
}

refs = []
def walk(value):
    if isinstance(value, dict):
        if "$ref" in value:
            ref = value["$ref"]
            assert ref.startswith("#/"), ref
            target = spec
            for token in ref[2:].split("/"):
                target = target[token.replace("~1", "/").replace("~0", "~")]
            refs.append(ref)
        for child in value.values():
            walk(child)
    elif isinstance(value, list):
        for child in value:
            walk(child)

walk(spec)
print(f"检查通过：{len(operations)} 个操作，{len(refs)} 处本地引用")
```

### 9.5 验证范围

本次环境没有安装独立的 `openapi-spec-validator`，也未执行 Swagger Editor、OpenAPI CLI 或其他完整规范校验器。已完成的证据支持 JSON 可解析、引用完整、要求覆盖与当前示例一致这些结论。

本次没有启动 Spring Boot、连接数据库或发送目标接口请求，也没有执行前端构建和业务单元测试。报告对应的是接口文档设计，现有代码未因本次文档编写发生变化。

## 10. 评分标准对照

| 评分项 | 具体实现 | 可定位证据 |
|---|---|---|
| A：角色设定与任务目标，1 分 | 角色为 API 架构师和规范审校员；任务固定为四项图书能力 | `PROMPTS.md` 第 1 节、第 2 节；本报告第 4 节 |
| B：OpenAPI 3.0 JSON 严格约束，1 分 | 明确 3.0.3、仅输出 JSON、禁止额外文本与 YAML，要求语法和引用复核 | System Prompt 第 1、2、12 条；`openapi.json` 根版本 |
| C：RESTful 路径设计，1 分 | 复数资源路径；GET 查询、POST 创建、PATCH 局部更新 | `openapi.json` 的 `paths`；本报告第 7 节 |
| D：参数与响应定义完整，1 分 | 分页和分类参数、请求 Schema、成功结构、HTTP 状态和错误结构 | `paths`、`components`；本报告第 6 至第 9 节 |
| E：确定性验证逻辑或 Few-Shot，1 分 | 三个 Few-Shot，加两轮复核方案和语义比较标准 | `PROMPTS.md` 第 1、4 节；本报告第 4.3、4.4 节 |

五项评分标准都能在现有文件中找到直接证据。评分项 E 的依据是已提供示例与验证逻辑，而不是已经证明模型输出完全确定；最终评分仍取决于课程审阅。

## 11. 现有边界与后续实现建议

若后续需要让运行中的电子书城与该目标契约一致，可以按以下顺序实施。这些是基于当前差异给出的建议，不是本作业已经完成的后端改动。

1. **实现目标路由与响应包装。** 在控制器提供目标路径，将列表、详情、创建和库存结果转换成对应响应结构，创建时返回 201 与实际资源地址。
2. **落实分页与分类查询。** 接收并校验 `page/size/category`，在数据层完成筛选和分页，再返回匹配集合的总数。补充稳定排序、越界页和空集合规则。
3. **实现独立库存写入。** 在服务层定位图书并只修改库存，保持书名、价格等字段不变；根据业务需要协调并发修改与订单扣减。
4. **补齐统一错误处理。** 将参数绑定错误、业务校验错误和图书不存在映射到约定状态与结构，并生成真实 `traceId`。
5. **对齐尚未完全表达的约束。** 补充书名、作者的非空白规则；根据实现需求明确金额最大值和整数上限。当前 `price` 未显式表达 `DECIMAL(10,2)` 的最大值，`int32/int64` 也没有另设 maximum。
6. **明确鉴权需求后补充安全定义。** 当前 JSON 没有 `securitySchemes` 或 `security`，不描述管理操作的身份校验；不能仅凭旧路径含有 `/admin` 就推断存在服务端鉴权。
7. **执行完整规范与集成验证。** 在实现完成后使用规范校验工具，并通过真实 HTTP 请求验证参数绑定、状态码、响应头、错误结构与数据库写入效果。

现有规范也没有定义库存版本号、并发冲突响应或幂等键，不应从“库存绝对值更新”的语义延伸推断这些机制已经存在。

## 12. 文件阅读与使用说明

建议先阅读 [openapi.json](./openapi.json) 了解最终契约，再结合本报告第 6 至第 8 节理解字段、请求和响应设计。需要检查提示词原文、对话真实性或确定性方案时，阅读 [PROMPTS.md](./PROMPTS.md)；需要按评分点定位证据时，阅读 [评分标准完成情况.md](./评分标准完成情况.md)。

`openapi.json` 可以作为后续接口实现、客户端适配和规范工具导入的输入。直接对现有 iteration3 发送本文的目标请求，并不能得到本规范承诺的结果；应先完成第 11 节所述的接口对齐，再进行联调。
