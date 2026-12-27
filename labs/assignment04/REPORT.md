> 公开整理版：移除了个人标识、私人会话和本机运行证据。文中实测数字属于原开发记录；当前复现请以 README 和仓库验证说明为准。

# 作业4实现报告：从源码理解虚拟线程与 JWT 无状态认证

这份报告供你自己读代码、复现和讲解使用。重点是把“改了什么、请求怎么走、为什么这样写、证据能说明什么”解释清楚。阅读依据包括本目录的《作业4.pdf》、当前开发源码、保留的作业3源码、脚本和测试记录；已有的《详细实现说明》作为辅助参考。

编写日期：2026-10-21。文中的运行数字引用目录中已有的验证记录，其中 HTTP 和浏览器记录生成于 2026-10-09；本次写报告没有重新启动 MySQL、执行并发请求或调用大模型。源码行为与历史测试结果在文中分别说明。

## 阅读导航

| 你现在想弄清楚什么 | 建议阅读 |
| --- | --- |
| 这次作业到底在原书店上加了什么 | 第1—3节 |
| 登录到查书的一次完整请求 | 第4节、第7—9节 |
| 虚拟线程怎么启用，为什么适合这次演示 | 第6节 |
| 为什么前端也要改、Token 如何保存和发送 | 第10节 |
| 原有订单、购物车、AI 助手是否重写 | 第11节 |
| 怎么启动、演示和排错 | 第12—13节、第17节 |
| 26项测试、100并发、截图各证明了什么 | 第14—15节 |
| 提交目录怎么来的，自己看代码应该从哪读 | 第16节、第18节 |
| 准备口头讲解时容易被问到的问题 | 第19节 |

## 1. 先理解这次作业的实际工作

### 1.1 作业要解决的两个问题

作业4的背景是让书店后端更适合后续多实例部署，并改善大量请求等待 I/O 时的处理方式。对应两个相互独立的改造方向：

1. **请求执行方式**：把后端提升到 Java 21，让嵌入式 Tomcat 使用虚拟线程处理 Web 请求；图书详情里增加可配置的阻塞等待，演示慢查询场景。
2. **请求身份识别方式**：登录成功时签发 JWT，之后每次访问 API 都从 `Authorization` 请求头验签并恢复身份，不依赖服务器保存登录 Session。

这两个方向都落实在原来的 Spring MVC/JPA 书店中。书籍、用户、购物车和订单仍在关系数据库里，React 页面仍通过 HTTP 调用后端。JWT 处理认证，虚拟线程处理请求执行，两者都没有替代书店业务代码。

### 1.2 要准确描述原作业3的起点

对照 `private-submission-3/assignment3` 的保留源码，原版本已经有用户名密码登录，但登录接口只返回 `UserResponse`，前端把用户对象保存在 `localStorage`。页面通过这个对象决定是否展示登录后的内容。

在所检查的原后端源码中，没有找到基于 `HttpSession` 的完整登录实现，也没有本次新增的 JWT 过滤器。因此，若你介绍自己的具体工作，更准确的表述是：

> 在原有账号登录和书店业务之上，补上了真正由后端执行的 JWT 无状态认证和权限检查，并将实际 Web 请求切换到 Java 21 虚拟线程。

“剥离 Session”是题目的架构目标；不能把本地改动说成删除了一套源码里原本不存在的 Session 认证系统。

### 1.3 题目要求与本项目的对应关系

| 题目内容 | 本项目的落点 | 你需要理解的关键 |
| --- | --- | --- |
| Spring Boot Web 图书 REST API | `BookController` 提供 `GET /api/books/{id}` | 资源路径、HTTP 方法、真实状态码、数据库查询 |
| Java 21 虚拟线程 | Maven Java版本为21，配置开启虚拟线程 | 请求本身运行在虚拟线程上 |
| 模拟慢速 I/O | 图书详情执行默认200 ms的 `Thread.sleep` | 等待发生在数据库查询之前 |
| JWT生成 | `UserController.login` 调用 `JwtService.issue` | 先校验账号，再签发有有效期的身份凭证 |
| 无状态过滤器 | `JwtAuthenticationFilter` 注册到 `/api/*` | 每次独立验签，仅在当前请求里保存身份 |
| 无凭证401、有效凭证200 | 过滤器、真实HTTP测试、截图 | HTTP状态码与JSON中的success是两回事 |
| 源码、脚本、文档提交 | 独立整理脚本与提交目录 | 排除依赖、构建产物和真实密钥 |

评分标准A—E各1分。当前源码和已有证据分别覆盖这五项；这表示材料有对应实现，不代替教师的最终评分。

## 2. 目录怎么分，哪份才是开发代码

以下目录树从本报告所在的外层 `assignment4/` 开始：

```text
assignment4/                          ← 本报告所在目录
├── 作业4.pdf                         ← 本次要求和评分标准
├── 作业3_AEA.pdf                     ← 上次要求，作为历史材料
├── 作业4实现报告.md                  ← 这份个人阅读报告
├── assignment4/                      ← 本次开发工程，下文称“工程根目录”
│   ├── bookstore-backend/
│   ├── bookstore-frontend/
│   ├── database/
│   ├── scripts/
│   ├── docs/
│   ├── README.md
│   ├── 详细实现说明.md
│   └── 评分标准完成情况.md
├── private-submission-3/               ← 本次保留的原作业3提交源码
├── private-submission-4/               ← 从开发工程筛选出的独立提交材料
│   ├── 评分标准完成情况.md
│   └── assignment4/
└── .assignment4-work/                ← 本机开发工具、日志、探查脚本等
```

外层还有本机凭证文件；报告只说明读取方式，不展示内容。

**改代码和理解实现时看内层 `assignment4/`。检查实际交付材料时看 `private-submission-4/`。** 两份目录有各自的文件副本，开发目录后续修改不会自动同步到已整理的提交目录。

`.assignment4-work/` 里有下载的JDK、调试日志和Postman探查材料。它提供本机工作环境，不是应用运行所必需的源码，也不是主要验收证据的目录。正式截图由工程中的Playwright脚本生成，不能因为工作目录里有Postman文件，就把全部截图描述为Postman截图。

后文未特别说明时，诸如 `scripts/verify-http.py`、`bookstore-backend/pom.xml` 的路径都相对于**内层工程根目录**。

## 3. 与原作业3相比，具体改了哪些文件

这里的清单来自两份源码的文件内容对照，排除了 `target`、`node_modules`、`dist` 等产物。它比“所有功能都重写了”更能说明实际工作量。

### 3.1 后端变化

Java文件的共同包路径是 `bookstore-backend/src/main/java/org/sjtu/se/bookstore/`。

| 文件 | 变化 | 实际职责 |
| --- | --- | --- |
| `pom.xml` | 修改 | Java 17→21；增加JJWT三个模块和测试用H2 |
| `config/AuthenticationConfig.java` | 新增 | 将JWT过滤器注册到Servlet容器 |
| `config/CorsConfig.java` | 修改 | 显式注册CORS过滤器、确定顺序、支持Authorization |
| `controller/BookController.java` | 修改 | 增加REST详情别名、模拟阻塞等待、支持两种API前缀 |
| `controller/RuntimeController.java` | 新增 | 报告请求线程类型、Java版本、Session与认证用户 |
| `controller/UserController.java` | 修改 | 登录成功返回JWT；登录失败使用401 |
| `dto/LoginResponse.java` | 新增 | 承载用户、Token类型、Token和有效期 |
| `security/JwtService.java` | 新增 | 加载密钥、签发Token、验证Token |
| `security/JwtPrincipal.java` | 新增 | 表示已经验签的请求身份 |
| `security/JwtAuthenticationFilter.java` | 新增 | 读取请求头、验签、权限检查、包装请求 |
| `src/main/resources/application.properties` | 修改 | 独立数据库、虚拟线程、JWT和模拟等待配置 |
| `src/test/java/.../security/JwtServiceTest.java` | 新增 | JWT算法及异常输入测试 |
| `src/test/java/.../security/StatelessHttpIntegrationTest.java` | 新增 | 真实Tomcat和HTTP下的综合验证 |

`service/impl/`、`repository/`、`entity/` 和 `assistant/` 中的原业务实现与保留的作业3版本一致。作业4的主要变化集中在请求入口、运行配置和认证边界。

### 3.2 前端变化

| 文件 | 修改目的 |
| --- | --- |
| `src/pages/LoginPage.jsx` | 接收新的登录响应，保存JWT和有效期 |
| `src/services/authService.js` | 管理用户、Token、本地到期时间 |
| `src/services/api.js` | 统一加Authorization，统一处理401，不发送Cookie |
| `src/services/bookService.js` | 详情改为请求复数形式 `/api/v1/books/{id}` |
| `src/App.jsx` | 图书列表、详情、AI助手也纳入登录保护 |
| `src/components/BookCard.jsx` | 封面加载失败时使用占位图 |
| `src/components/BookDetailPanel.jsx` | 详情封面同样提供失败回退 |
| `public/images/book-placeholder.svg` | 新增源码形式的占位图 |
| `src/pages/AuthPage.css` | 移除不存在的注册背景JPG引用 |

`RequireAuth`、`RequireRole` 和 `ProfilePage` 是沿用的组件。它们通过新版 `authService` 获得新的认证语义，因此“参与JWT流程”不等于“这个文件本次被修改”。

### 3.3 SQL与工程材料

两个SQL文件都从原数据库名改为 `bookstore_assignment4`；主初始化SQL去掉了原来的删表做法。工程另外提供启动、初始化、测试、截图和提交整理脚本，以及JSON验证记录、构建摘要和截图。

这份新报告放在外层目录，和个人阅读用途保持一致。提交整理脚本从内层工程的指定文件夹和文件清单取材料，不会自动收录它。

## 4. 整体架构：一次操作经过哪些层

### 4.1 每一层各管什么

| 层或组件 | 负责什么 | 不应把什么工作归给它 |
| --- | --- | --- |
| React页面 | 输入、展示、页面跳转 | 最终判断管理员权限 |
| `authService` | 保存和读取浏览器凭证 | 验证JWT密码学签名 |
| `api.js` | HTTP请求和通用错误处理 | 查数据库 |
| Tomcat请求执行器 | 调度处理请求的线程 | 识别用户是否有管理员权限 |
| CORS过滤器 | 浏览器跨域规则 | 替代JWT认证 |
| JWT过滤器 | 身份验证和当前路径的授权 | 订单结算、库存计算 |
| Controller | HTTP路径、参数、响应 | 保存登录会话 |
| Service | 书店业务规则 | 信任前端自报的身份 |
| Repository/JPA | 查询和更新数据库 | 判断浏览器是否登录 |
| MySQL | 持久化业务数据 | 保存本实现的登录Session |

### 4.2 登录、查书的时序

```mermaid
sequenceDiagram
    participant U as 用户/React
    participant C as CORS过滤器
    participant F as JWT过滤器
    participant UC as UserController
    participant J as JwtService
    participant BC as BookController
    participant DB as Service/JPA/数据库
    U->>C: POST /api/v1/users/login
    C->>F: 跨域检查通过
    F->>UC: 公开POST登录路径，放行
    UC->>DB: 校验用户名、密码、enabled
    DB-->>UC: 返回User
    UC->>J: issue(user)
    J-->>UC: 带签名与exp的JWT
    UC-->>U: 200，data中含user与accessToken
    Note over U: 保存用户、Token和本地到期时间
    U->>C: GET /api/books/1 + Bearer Token
    C->>F: 跨域检查通过
    F->>J: verify(token)
    J-->>F: JwtPrincipal
    F->>BC: 当前请求中附着已验证身份
    Note over BC: 默认sleep 200 ms，当前线程是虚拟线程
    BC->>DB: 按id查真实图书
    DB-->>BC: Book或空结果
    BC-->>U: 200 + BookResponse，或404
```

CORS、JWT过滤器和Controller在这条普通同步请求链中执行；不是Controller先处理完业务，再判断用户是否有权访问。缺少Token时请求在JWT过滤器处结束，根本不会进入图书查询方法。

## 5. 图书REST接口：路径、数据和状态码

### 5.1 Spring如何组合出路径

`BookController` 的类级配置是：

```java
@RequestMapping({"/api/v1", "/api"})
```

详情方法的配置是：

```java
@GetMapping({"/books/{id}", "/book/{id}"})
```

类路径与方法路径组合，所以实际存在四个详情映射：

| 路径 | 作用 |
| --- | --- |
| `GET /api/books/{id}` | 与题目示例一致的资源接口 |
| `GET /api/v1/books/{id}` | 前端目前使用的版本化接口 |
| `GET /api/v1/book/{id}` | 原作业3单数路径兼容 |
| `GET /api/book/{id}` | 两组映射自然组合出的另一个别名 |

图书列表则映射到 `/api/books` 和 `/api/v1/books`。这里没有复制四套查书代码，所有详情别名都进入同一个Java方法。

### 5.2 查书的具体调用链

认证通过后，执行顺序是：

```text
BookController.getBook(id)
  → Thread.sleep(Math.max(0, queryDelayMs))
  → BookService.getBookById(id)
  → BookServiceImpl.getBookById(id)
  → BookRepository.findById(id)
  → JPA/数据库
  → Optional<Book>
  → BookResponse.from(book)
  → ResponseEntity
```

`BookServiceImpl.getBookById` 直接复用 `JpaRepository` 提供的 `findById`。`Optional` 表达“可能存在、可能不存在”，Controller据此选择200或404。

`BookResponse` 是给接口用的数据对象，包含 `id`、`title`、`author`、`isbn`、`price`、`cover`、`category`、`publisher`、`stock` 和 `description`。数据库实体先经过 `from` 转换再返回，让接口字段有明确边界。

### 5.3 成功和失败分别长什么样

有合法Token且图书存在时，直接返回图书对象。下面只展示部分字段：

```http
HTTP/1.1 200
Content-Type: application/json
X-Thread-Virtual: true

{
  "id": 1,
  "title": "深入理解计算机系统",
  "price": 138.9,
  "stock": 1000
}
```

缺少Token时，返回的是过滤器生成的错误包：

```http
HTTP/1.1 401
WWW-Authenticate: Bearer
Content-Type: application/json;charset=UTF-8

{
  "success": false,
  "message": "请携带 Authorization: Bearer <token>",
  "data": null
}
```

这是两个不同的响应形状：图书成功结果是裸 `BookResponse`，登录和通用错误使用 `ApiResponse` 包装。前端相应地在登录服务读取 `response.data`，在图书服务直接处理图书对象。

### 5.4 为什么要区分401、403、404

| 情况 | 返回值 | 含义 |
| --- | --- | --- |
| 没有Token、Token无效或过期 | 401 | 未建立可信身份 |
| 普通用户请求管理员接口 | 403 | 身份已确认，但没有权限 |
| 用户请求另一个人的资源 | 403 | 身份与资源归属不一致 |
| 合法身份查不存在的图书 | 404 | 资源不存在 |
| 合法身份查存在图书 | 200 | 查询成功 |

没有Token去查不存在的图书仍先得到401，原因是认证先于资源查询。登录错误密码也返回401；注册表单或原有业务参数校验错误通常返回400。不能把整个后端的所有错误都概括成401。

## 6. Java 21虚拟线程：从配置到实际请求

### 6.1 三个地方共同决定是否生效

首先，`pom.xml` 使用 Spring Boot `3.2.4`，并声明：

```xml
<java.version>21</java.version>
```

其次，`application.properties` 声明：

```properties
spring.threads.virtual.enabled=true
spring.main.keep-alive=true
```

最后，运行时确实要使用JDK21。`common.ps1` 检查 `java -version`，不是21就停止；已有记录中的运行时是 `21.0.12.1+1-LTS`，测试摘要还记录了编译后class主版本号65。

只修改Maven版本不能证明请求调度已改变；只写开关但使用错误运行环境也不能完成演示。这里同时有编译目标、配置和真实请求的线程检查。

Spring Boot 3.2.4支持在Java21及以上通过该配置启用虚拟线程，`keep-alive` 则用于在相关线程均为daemon时保持JVM运行。后者不是开启虚拟线程的核心开关。[依据：Spring Boot 3.2.4官方文档](https://docs.spring.io/spring-boot/docs/3.2.4/reference/html/features.html#features.spring-application.virtual-threads)

### 6.2 这个机制在本题中有什么意义

平台线程与操作系统线程密切对应，许多请求同时等待时，需要占用相应的平台线程资源。虚拟线程由JVM调度到承载线程上；在可卸载的阻塞等待中，可以释放承载线程去执行其他任务。这里的 `Thread.sleep` 是适合观察这种行为的等待示例。[依据：Java 21虚拟线程文档](https://docs.oracle.com/en/java/javase/21/core/virtual-threads.html)

对本项目最直接的理解是：Controller仍按同步顺序写“等待→查询→返回”，但大量等待中的请求不必各自长期占住一个平台工作线程。它改变并发等待的承载成本，不会把单次200 ms等待自动缩短，也不会增加CPU核心数。

源码没有在Controller里另开一个虚拟线程，再让原请求线程阻塞等它结束。开启开关后，实际Tomcat请求处理本身就由虚拟线程承载。后面的运行接口和真实HTTP测试就是为了检查这一点。

### 6.3 为什么sleep放在获取数据库连接之前

详情方法的核心顺序是：

```java
Thread.sleep(Math.max(0, queryDelayMs));
return bookService.getBookById(id)
        .map(BookResponse::from)
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
```

`queryDelayMs` 来自 `bookstore.query-delay-ms`，再由环境变量 `BOOK_QUERY_DELAY_MS` 覆盖，默认200。

这段代码有四个具体含义：

1. 等待发生在处理HTTP请求的当前线程上，可以通过请求线程检查验证。
2. `Math.max(0, ...)` 避免负数造成sleep参数错误；设置0可关闭模拟。
3. 等待时尚未进入本次JPA查书调用，不会为了模拟慢查询先借出一个JDBC连接再占着它睡眠。
4. 等待结束后仍查真实数据库，返回内容不是为了演示并发临时构造的固定图书。

它模拟的是“进入查询前的一段阻塞等待”，不等同于真的在MySQL里执行200 ms慢SQL，也不能据此推断数据库同时执行了100个慢查询。

模拟等待只加在**详情接口**上。列表、登录、购物车等接口没有统一插入200 ms延迟。

### 6.4 怎么观察真实请求线程

JWT过滤器在方法开始处读取：

```java
Thread thread = Thread.currentThread();
response.setHeader("X-Thread-Virtual", Boolean.toString(thread.isVirtual()));
response.setHeader("X-Thread-Name", thread.getName());
```

这使成功响应和多数由JWT过滤器拒绝的响应都能带上线程证据。`tomcat-handler-65` 这样的名字本身不能证明线程类型，关键是运行时的 `isVirtual()`。

`GET /api/v1/runtime` 再在Controller内部独立读取当前线程，并返回：

```json
{
  "javaVersion": "21.0.12.1+1-LTS",
  "virtual": true,
  "threadName": "tomcat-handler-65",
  "sessionCreated": false,
  "authenticatedUser": "demo"
}
```

这是已有记录中的一次结果，线程名会随运行变化。返回字段 `sessionCreated` 的实现是 `request.getSession(false) != null`，严格含义是“检查时是否已经有关联Session”。它没有记录整个服务器运行期间所有请求的Session行为，也不会因为检查而创建Session。

正常CORS预检可能在更靠前的CORS过滤器直接返回，所以它没有线程响应头并不表示虚拟线程失效。

### 6.5 虚拟线程没有替你解决的事情

本次没有新增数据库连接池容量设置、缓存、限流或平台线程对照基准。数据库连接数、SQL效率和CPU仍然决定系统的实际处理上限。原有下单和库存事务也需要按业务规则保证正确性，不能由“开启虚拟线程”自动获得。

因此本作业合理的结论是：已配置并验证Web请求使用虚拟线程，且在现有等待场景中完成并发功能验证。性能结论需要限定在已有测试的范围内。

## 7. JWT签发：用户怎样获得可信凭证

主要源码：[JwtService.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/security/JwtService.java)、[UserController.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/controller/UserController.java)。

### 7.1 Maven为什么引入三个JJWT模块

| 模块 | Maven作用域 | 在本项目中的用途 |
| --- | --- | --- |
| `jjwt-api:0.12.6` | 默认编译作用域 | 编译时可使用 `Jwts`、`Claims` 等API |
| `jjwt-impl:0.12.6` | runtime | 运行时提供实际实现 |
| `jjwt-jackson:0.12.6` | runtime | JWT JSON序列化与反序列化支持 |

业务代码没有自己拼接字符串实现签名校验，而是通过库生成和验证签名Token。代码采用的 `verifyWith`、`parseSignedClaims` 也是该版本官方使用方式。[依据：JJWT 0.12.6文档](https://github.com/jwtk/jjwt/blob/0.12.6/README.adoc)

### 7.2 登录之前，先校验数据库账号

`POST /api/v1/users/login` 接收 `LoginRequest` 后，先进入原来的 `UserServiceImpl.login`：

1. 用户名必须非空。
2. 密码必须非空。
3. 对用户名trim后，从数据库查询用户。
4. 将提交的密码与数据库中的演示密码比较。
5. 检查 `enabled` 为true。
6. 返回数据库里的User。

因此JWT里的id和role来自后端读取的用户记录，不来自请求体里用户自行填写的role。原来的注册逻辑也将新用户角色固定为 `CUSTOMER`。

这次仍沿用原演示项目的明文密码存储与比较。JWT解决后续请求凭证问题，并没有顺便把密码系统升级为哈希存储。

### 7.3 登录响应为什么新增LoginResponse

原来的登录结果只返回用户对象；现在需要把用户显示信息和真正的访问凭证一起送给前端：

```java
public record LoginResponse(
        UserResponse user,
        String accessToken,
        String tokenType,
        long expiresIn) {}
```

外面仍包一层 `ApiResponse`。响应结构示意如下，Token使用占位符：

```json
{
  "success": true,
  "message": "登录成功",
  "data": {
    "user": {"id": 1, "username": "demo", "role": "CUSTOMER"},
    "accessToken": "<登录时实际签发的JWT>",
    "tokenType": "Bearer",
    "expiresIn": 3600
  }
}
```

`UserResponse` 不包含密码。成功登录响应添加 `Cache-Control: no-store`；凭证不应作为可复用缓存内容。校验失败的 `IllegalArgumentException` 在登录方法中被转换成HTTP401，并附带 `WWW-Authenticate: Bearer`。

### 7.4 Token里面实际写了什么

`JwtService.issue(User user)` 的主要代码是：

```java
Instant now = Instant.now();
return Jwts.builder().issuer(issuer).subject(user.getId().toString())
        .claim("username", user.getUsername()).claim("role", user.getRole())
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plusSeconds(ttlSeconds)))
        .signWith(key, Jwts.SIG.HS256)
        .compact();
```

| Claim | 内容 | 后续用途 |
| --- | --- | --- |
| `iss` | 默认 `bookstore-assignment4` | 验证凭证属于本应用的签发配置 |
| `sub` | 用户数据库id的字符串 | 用户资源归属检查 |
| `username` | 用户名 | 请求Principal和运行诊断 |
| `role` | `ADMIN` 或 `CUSTOMER` | 管理员接口授权 |
| `iat` | 签发时间 | 检查声明存在且未在未来 |
| `exp` | 签发时间加TTL | 限制可用期限 |

这里的签名算法是HS256。它提供完整性和来源校验，项目没有对载荷进行加密；不要把“带签名”理解成“用户看不到载荷内容”。

### 7.5 密钥和TTL在哪里来

配置中有：

```properties
security.jwt.secret=${JWT_SECRET}
security.jwt.issuer=bookstore-assignment4
security.jwt.ttl-seconds=${JWT_TTL_SECONDS:3600}
```

`JwtService` 构造时做Base64解码，要求原始密钥至少32字节、TTL大于0，然后调用 `Keys.hmacShaKeyFor` 创建 `SecretKey`。要求是“解码后至少32字节”，不是“随便输入32个字符”。

源码没有真实JWT密钥默认值。正常通过启动脚本运行时，`common.ps1` 的逻辑是：

1. 已设置 `JWT_SECRET` 就直接使用环境值。
2. 否则检查 `%LOCALAPPDATA%/BookstoreAssignment4/jwt-secret.txt`。
3. 文件不存在时，用系统密码学随机数生成器产生32字节，Base64编码后写入文件。
4. 文件存在时以UTF-8读取并复用。
5. 将值放入当前启动进程的环境变量，由Spring读取。

这样同一台机器后端重启时默认继续使用原密钥，尚未过期的Token不会仅因重启而全部失效。若换机器或运行多个实例，需要显式提供一致的密钥；每台机器分别自动生成的密钥不会天然相同。

## 8. JWT验证：后端为什么相信这个Token

### 8.1 解码和验证是两种操作

浏览器可以保存或展示Token，但这不赋予Token可信性。真正的验证在每个受保护请求进入时由后端完成。

`JwtService.verify` 先执行：

```java
Claims claims = Jwts.parser()
        .verifyWith(key)
        .requireIssuer(issuer)
        .build()
        .parseSignedClaims(token)
        .getPayload();
```

这一步要求签名可由当前密钥验证，并要求issuer符合配置。库也对存在的过期声明进行检查；源码随后明确要求 `exp` 存在，避免接受“完全没写过期时间”的Token。

### 8.2 验签之后仍要检查身份声明

应用额外检查：

| 检查 | 拒绝什么情况 |
| --- | --- |
| `Long.parseLong(sub)` 且id>0 | 用户id缺失、无法转换、非正数 |
| username非空白 | 缺少可用用户名 |
| role只允许ADMIN/CUSTOMER | 未知或缺失角色 |
| exp非空 | 永不过期式的缺失过期声明 |
| iat非空 | 缺少签发时间 |
| iat不能晚于服务器当前时间 | 使用未来签发时间 |

验证成功返回 `new JwtPrincipal(id, username, role)`。它是实现 `java.security.Principal` 的record，记录本次请求已经验证过的身份。

这里列出的是源码显式执行的检查，不能扩写成“实现了全部JWT声明约束”。例如项目没有增加audience、refresh token、Token唯一编号和吊销检查。

### 8.3 为什么改载荷不能变成管理员

如果客户端把载荷中的 `role` 从 `CUSTOMER` 改成 `ADMIN`，签名对应的内容也改变了。没有服务端密钥就无法生成与新内容匹配的有效签名，因此验签失败，过滤器返回401。

如果只修改前端保存的用户对象，可能影响导航栏或页面守卫的显示，但发到后端的原Token角色仍是CUSTOMER，管理员接口返回403。最终权限由后端信任的签名声明决定。

### 8.4 为什么每次请求都能独立认证

验签所需信息是请求里的Token，以及服务端已有的密钥、issuer和时间等配置。认证过程没有去登录Session表或Token缓存里查“这个浏览器之前有没有登录”。因此另一个配置相同的实例也能验证它。

无状态指的是**认证不依赖某个实例保存的登录会话**。密钥配置、数据库中的账号、购物车和订单仍然存在，不能把无状态理解为整个应用没有状态。

## 9. JWT过滤器：请求在哪里被拦住

主要源码：[JwtAuthenticationFilter.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/security/JwtAuthenticationFilter.java)、[AuthenticationConfig.java](bookstore-backend/src/main/java/org/sjtu/se/bookstore/config/AuthenticationConfig.java)。

### 9.1 怎样确保过滤器真的执行

项目没有使用Spring Security的 `SecurityFilterChain`；`pom.xml` 也没有引入Security Starter。这是一套直接注册的Servlet过滤器实现：

```java
var registration = new FilterRegistrationBean<>(
        new JwtAuthenticationFilter(jwt, mapper));
registration.addUrlPatterns("/api/*");
registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
```

过滤器继承 `OncePerRequestFilter`。覆盖范围是 `/api/*`，包括图书、用户、购物车、订单、统计、AI助手和runtime，不能只保护截图里的一个接口。

### 9.2 doFilterInternal逐步拆解

这个方法可以按八步读：

1. 记录当前请求线程信息到响应头。
2. 取得 `request.getServletPath()`，用于公开路径与权限判断。
3. 对OPTIONS和指定的POST登录/注册放行。
4. 读取Authorization，检查Bearer方案和非空Token。
5. 调用 `JwtService.verify`；异常则返回401。
6. 判断是否管理员路径；角色不符则返回403。
7. 判断是否个人资源路径；路径userId不符则返回403。
8. 用包装请求提供Principal，调用后面的过滤链与Controller。

前七步任何拒绝分支都会 `return`，不会继续执行Controller。

### 9.3 为什么登录和注册要公开，而且只公开POST

白名单是两个精确路径：

```text
POST /api/v1/users/login
POST /api/v1/users/register
```

用户还没有Token时就必须能登录；否则会形成“先有Token才能拿Token”的死循环。方法与路径同时匹配，也避免把整个 `/api/v1/users/**` 都放开。

例如 `GET /api/v1/users` 是管理员用户列表，并不在白名单里。`GET /api/v1/users/login` 也不会仅因路径叫login就跳过JWT检查；认证通过后，它是否有对应Controller方法再由Spring处理。

### 9.4 Authorization怎样解析

源码要求以 `Bearer ` 开始，方案名比较忽略大小写；截取后trim，再验证非空内容。示意请求头如下：

```http
Authorization: Bearer <accessToken>
```

缺失请求头、使用Basic、Bearer后为空都会直接401。项目没有从URL参数、JSON请求体或JSESSIONID里提取JWT，也没有把任何“非空字符串”当作已认证。

### 9.5 管理员权限规则

以下路径要求JWT的role等于ADMIN：

| 路径规则 | 覆盖业务 |
| --- | --- |
| `/api/v1/admin/`前缀 | 管理书籍、管理订单、管理员统计 |
| `/api/admin/`前缀 | BookController组合出来的非版本化管理映射 |
| 精确 `/api/v1/users` | 用户列表 |
| `/api/v1/users/{数字id}/enable` 或 `/disable` | 用户启用、禁用 |

过滤器检查范围可以比Controller现有映射更宽。比如测试用 `GET /api/admin/books` 验证普通用户会先被403拒绝，但Controller并未提供该路径的GET管理员列表方法；不能据此宣称有效管理员调用这个GET一定返回200。

### 9.6 用户资源归属规则

正则规则匹配：

```text
/api/v1/users/{数字userId}/cart...
/api/v1/users/{数字userId}/orders...
/api/v1/users/{数字userId}/stats...
```

然后比较路径中的userId和已验证Token中的sub。例如demo的sub为1：

| 请求 | 结果 |
| --- | --- |
| demo访问 `/api/v1/users/1/orders` | 通过归属检查，进入订单服务 |
| demo访问 `/api/v1/users/2/orders` | 403，Controller不执行 |
| admin访问 `/api/v1/admin/orders` | 通过管理员检查 |
| admin访问 `/api/v1/users/1/orders`，而admin的sub为2 | 仍因归属不符返回403 |

管理员查看全体订单走专用admin接口。当前规则没有给管理员“访问所有人的个人路径”的例外。

### 9.7 已验证身份怎么传给Controller

过滤器没有把用户写进Session，也没有设置全局的“当前用户”变量。它包装当前请求，重写：

```java
getUserPrincipal()  // 返回JwtPrincipal
getRemoteUser()     // 返回签名用户名
isUserInRole(role)  // 比较签名角色
```

runtime接口通过 `request.getUserPrincipal().getName()` 读取认证用户名。购物车、订单等原Controller仍按路径id调用Service，但到达它们之前，过滤器已经校验路径id与Token身份一致。

### 9.8 拒绝响应是怎样生成的

`reject` 设置真实HTTP状态码、JSON内容类型、UTF-8编码，再用Jackson写出 `ApiResponse.fail(message)`。401额外设置 `WWW-Authenticate: Bearer`；403不添加这个挑战头。

Token过期、格式错误、签名损坏等统一返回“Token无效或已过期，请重新登录”。内部异常细节、完整Token和密钥不会由这个错误响应输出。

### 9.9 CORS为什么必须排在JWT之前

CORS过滤器顺序是 `Ordered.HIGHEST_PRECEDENCE`，JWT是它加10，数值更小的CORS先执行。

浏览器发送含Authorization的跨域请求时，可能先发OPTIONS预检。预检本身不需要JWT；允许之后，浏览器才继续实际请求。实际请求即使最终是401，也需要正确的跨域响应头，前端脚本才读得到状态并跳转登录。

当前配置允许HTTP的localhost与127.0.0.1任意端口，支持GET、POST、PUT、PATCH、DELETE、OPTIONS，允许请求头并暴露以下响应头：

```text
X-Thread-Virtual
X-Thread-Name
WWW-Authenticate
```

配置 `allowCredentials=false`，与前端不使用Cookie凭证一致。它服务于本机演示；如果把前端部署到其他域名，需要相应调整允许来源。

旧说明记录过一个浏览器问题：仅给Bean加顺序注解没有达到预期Servlet注册顺序，JWT先返回401导致缺少CORS头。当前实现改成显式 `FilterRegistrationBean<CorsFilter>`；集成测试也检查“真实401包含Access-Control-Allow-Origin”，因此错误路径同样受验证。

## 10. 前端怎样接上JWT，而不是只显示“已登录”

主要源码：[authService.js](bookstore-frontend/src/services/authService.js)、[api.js](bookstore-frontend/src/services/api.js)、[LoginPage.jsx](bookstore-frontend/src/pages/LoginPage.jsx)。

### 10.1 登录页面与userService之间的返回值

`userService.loginUser` 发POST登录请求后，先从后端 `ApiResponse` 中取出data：

```js
return request('/api/v1/users/login', {
  method: 'POST',
  body: JSON.stringify(payload),
}).then((response) => response.data)
```

因此LoginPage可以直接解构：

```js
const { user, accessToken, expiresIn } = await loginUser(values)
setCurrentUser(user, accessToken, expiresIn)
navigate(from, { replace: true })
```

这里的 `from` 优先取页面守卫传来的原访问位置，否则默认 `/books`。当前代码只取原位置的pathname，并不恢复完整query和hash。

### 10.2 为什么localStorage里有三个键

| 键 | 内容 | 用途 |
| --- | --- | --- |
| `bookstore.currentUser` | 用户JSON对象 | 姓名、角色、联系方式、页面导航 |
| `bookstore.accessToken` | 后端签发的JWT字符串 | HTTP Authorization凭证 |
| `bookstore.expiresAt` | 浏览器计算的毫秒时间戳 | 前端提前发现本地过期状态 |

本地到期时间的计算是：

```js
Date.now() + expiresIn * 1000
```

后端的expiresIn单位为秒，JavaScript时间戳单位为毫秒，所以需要乘1000。后端仍以Token中的exp为准，浏览器里修改expiresAt不能延长Token真实有效期。

### 10.3 getAccessToken与getCurrentUser的配合

`getAccessToken` 每次读取时检查Token和expiresAt是否存在，以及本地时间是否已到期。无效就清理三个键并返回null。

`getCurrentUser` 先调用 `getAccessToken`，凭证可用才读取用户JSON；JSON解析失败也清理状态。这修复了原来“只在localStorage写一个用户对象，就被页面认为已经登录”的基本问题。

但前端检查只是页面体验层：它不验签；用户手动写入一个假Token并设置未来到期时间，仍可能暂时通过前端的存在性检查。接下来的后端请求会验签失败并返回401。

当前代码没有后台自动刷新计时器；本地过期检查发生在读取凭证时。前端本地时间和服务器时间也可能不同，所以它不能替代后端校验。

### 10.4 为什么编辑个人资料不能清掉Token

`ProfilePage` 沿用旧调用：

```js
setCurrentUser({ ...currentUser, ...nextData })
```

它只想更新本地显示信息，没有提供新Token。新版 `setCurrentUser` 总会更新用户对象，但只有传入accessToken且expiresIn>0时才重写Token和到期时间。因此资料修改不会意外覆盖凭证。

这也说明一个边界：这个页面的保存仍是**浏览器本地资料更新**，没有新增数据库资料修改接口。修改本地username也不会重新签发JWT，runtime里读到的仍是签名时的用户名。

### 10.5 api.js怎样统一加请求头

所有业务服务复用 `request(path, options)`。其fetch参数的关键顺序是：

```js
{
  ...options,
  credentials: 'omit',
  headers: {
    'Content-Type': 'application/json',
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
    ...(options.headers ?? {}),
  },
}
```

先展开options，再单独构造headers，使调用者提供其他选项时仍能保留默认请求头。调用者的显式headers最终合并，所以如确实传入同名Authorization，仍可覆盖默认值。

`credentials: 'omit'` 明确不随这些请求发送Cookie，也不靠Cookie接收登录会话。认证凭证由代码直接写入Authorization。它不会阻止显式设置的Bearer请求头。

`API_BASE_URL` 来自Vite环境变量 `VITE_API_BASE_URL`，默认 `http://localhost:8080`。因此后端改端口后，前端也需要调整地址，修改后重新启动Vite或重新构建。

### 10.6 后端返回401以后发生什么

`request` 发现 `response.ok` 为false后：

1. 如果状态是401，清除用户、Token和本地到期时间。
2. 当前页面不在 `/login`，且请求本身不是登录请求时，用 `window.location.assign('/login')` 跳转。
3. 读取响应文本，尝试解析JSON中的message。
4. 将错误抛给调用页面，让页面显示提示。

登录密码错误时也会清理旧凭证，但不会为登录请求再额外触发跳转。403则只是权限错误，不会按这段逻辑清除当前登录。

如果响应不是JSON，代码回退到文本错误；204响应返回null；正常JSON响应则返回 `response.json()`。401分支使用整页导航，因此“Token在后端已失效”可以跨页面统一回到登录入口。

### 10.7 前端路由守卫与后端授权怎样配合

`App.jsx` 现在把以下页面放在 `RequireAuth` 下：图书列表、详情、AI助手、购物车、订单、个人统计和资料。管理员页面再套 `RequireRole role="ADMIN"`。

这两层的作用是减少无效页面访问并提供跳转体验。后台API仍通过JWT过滤器独立检查角色与资源归属。即使绕开React路由、手动发HTTP请求，也必须携带可验证的Token。

登录界面的“记住我”“忘记密码”仍是沿用的UI，本次没有补上对应业务逻辑。不要把localStorage持久化等同于实现了完整的“记住我”策略或找回密码流程。

### 10.8 封面缺失为什么也要处理

SQL中的封面字段保留JPG路径，但原提交没有提供这些JPG文件。`BookCard` 和 `BookDetailPanel` 现在在空值或加载失败时回退到 `book-placeholder.svg`；注册页去掉不存在的背景图引用。

这是让原书店在新交付中可读、可演示的适配，不影响图书数据库查询与JWT流程，也不表示补齐了所有原始封面。

## 11. 原有书店业务与AI助手如何保留

### 11.1 数据库六张表仍然承担原业务

| 表 | 主要内容 | 与本次认证改造的关系 |
| --- | --- | --- |
| `users` | 用户名、演示密码、角色、enabled、联系方式 | 登录时读出可信身份来源 |
| `books` | 书目信息、价格、库存 | 详情接口的真实数据来源 |
| `carts` | 用户购物车，user_id唯一 | 由用户资源路径保护 |
| `cart_items` | 购物车中的图书和数量 | 原有增改删逻辑继续使用 |
| `orders` | 订单号、归属用户、状态、金额 | 普通用户按归属访问，管理员走专用接口 |
| `order_items` | 图书快照、单价、数量、小计 | 原订单展示与统计基础 |

数据库没有新增“登录Session表”。购物车和订单的持久化是业务状态，不妨碍认证采用无状态方案。

### 11.2 购物车与订单的原业务规则还在

购物车服务仍负责获取或创建用户购物车、校验数量大于0、检查库存、合并相同书目、限制条目属于当前购物车。过滤器先验证URL里的userId属于当前身份，Service再验证条目确实属于相应购物车。

订单服务仍负责购物车结算、直接购买、生成订单明细和取消订单。创建与取消方法保留 `@Transactional`。扣减库存用的是带条件的更新：

```sql
update Book b
set b.stock = b.stock - :quantity
where b.id = :bookId and b.stock >= :quantity
```

返回更新行数为0就抛出库存不足异常，由事务回滚关联写入。取消只允许pending订单，并恢复库存。这些规则来自原作业，并没有因为JWT接入而重写。

**本次100并发测试执行的是只读图书详情。** 它没有验证100个用户并发下单、同一订单并发取消或支付幂等，不能拿读接口的结果替代交易并发正确性验证。

### 11.3 AI助手仍然是原来的工具调用系统

`AssistantController` 的聊天、工具定义和政策索引状态API仍在 `/api/v1/assistant` 下。它们现在和其他 `/api/*` 接口一起受JWT保护，前端也通过统一request自动携带Token。

核心流程保留为：

```text
用户问题 + 有限历史
  → AssistantService组织模型上下文
  → 模型选择工具
  → search_book_catalog：查询MySQL书目
  → query_store_policy：检索本地政策片段
  → 工具结果作为tool消息返回模型
  → 模型继续调用或给出答复
  → 前端展示答复和公开工具轨迹
```

源码保留最多12条合法历史、单条当前问题2000字符限制、最多6轮循环。政策索引使用本地2048维哈希TF-IDF特征向量，按相似度和局部规则检索；不是这次新增的外部向量数据库。工具轨迹里的thought是系统生成的公开动作摘要。

本次已有的AI保留验证仅展示一次 `deepseek-v4-flash` 查“小王子”的成功调用，结果有价格、库存和 `search_book_catalog` 轨迹。它证明这条功能路径当时能通过JWT后的系统继续运行，不能单凭这一条记录声称重新验收了所有多轮和政策组合问题。

代码对配置模型要求名称包含flash且不含pro。报告中的模型字符串只是本地实现和当时记录的值，不作为外部服务当前可用模型列表。

### 11.4 AI聊天历史为什么不等于登录Session

聊天接口由请求携带历史，服务在当前调用里构造上下文和工具轨迹；这与服务器按JSESSIONID保存登录用户是不同问题。要判断认证是否无状态，应看JWT验证是否依赖前一次登录的服务器会话，而不是只要程序里有List或数据库就认定它有登录Session。

## 12. 配置与启动脚本如何配合

### 12.1 关键配置对照

| 配置/环境变量 | 默认或来源 | 实际影响 |
| --- | --- | --- |
| `java.version` | Maven中为21 | 编译目标 |
| `spring.threads.virtual.enabled` | true | 启用框架的虚拟线程支持 |
| `spring.main.keep-alive` | true | 保持JVM存活 |
| `SERVER_PORT` | 8080 | 后端监听端口 |
| `DB_URL` | 本机bookstore_assignment4的JDBC URL | 后端连接目标数据库 |
| `DB_USERNAME` | root | 数据库账号 |
| `DB_PASSWORD` | 启动环境或外层passwd | 数据库密码 |
| `JWT_SECRET` | 环境或应用外随机密钥文件 | Token签名和验签 |
| `JWT_TTL_SECONDS` | 3600 | Token有效秒数 |
| `BOOK_QUERY_DELAY_MS` | 200 | 详情接口模拟等待 |
| `VITE_API_BASE_URL` | http://localhost:8080 | 浏览器调用后端的地址 |
| `DEEPSEEK_API_KEY` / `DEEPSEEK_API_KEY_FILE` | 外部配置 | 原AI助手调用凭证 |
| `DEEPSEEK_MODEL` | deepseek-v4-flash | 原AI助手模型配置 |

配置文件中的数据库密码还保留字面默认值 `password`，但标准后端启动脚本要求先得到DB_PASSWORD，否则拒绝启动。这个默认值不代表本机真实数据库密码。

`spring.jpa.hibernate.ddl-auto=none` 和 `spring.sql.init.mode=never` 表示应用启动时不替你初始化这些SQL。因此第一次跑应用前要先完成独立的数据库初始化。

### 12.2 common.ps1的执行顺序

后端启动与测试脚本都会先点加载 `common.ps1`：

1. 根据脚本位置计算工程根目录与外层工作目录。
2. 没有DB_PASSWORD时，尝试UTF-8读取外层passwd。
3. 未指定AI Key配置时，尝试定位外层 `.deepseek_key`。
4. 填充默认flash模型，并拒绝不符合限制的名称。
5. 准备外部JWT签名密钥。
6. 如果外层 `.assignment4-work/jdk21` 存在，选取其中第一个JDK目录作为JAVA_HOME。
7. 将JAVA_HOME/bin放到PATH前面，检查Java确实为21。

第6步有一个容易忽略的细节：**本地工作目录的JDK存在时，脚本会覆盖你预先设置的JAVA_HOME。** 这有利于复用原来验证过的环境，但排查“明明设置了另一个JDK，为什么没有用上”时，需要看这里。提交环境没有这个工作目录时，使用你自行提供的JAVA_HOME/PATH。

测试脚本虽然加载了同一份common，但HTTP集成测试覆盖成H2和测试密钥，不依赖MySQL或真实AI Key。

### 12.3 数据库初始化为什么单独写脚本

`init-db.py` 使用Python标准库调用mysql命令行程序。执行前先检查 `information_schema.tables` 中 `bookstore_assignment4` 的表数量：

```text
目标库无表 → 导入主SQL → 导入演示图书SQL
目标库已有表 → 直接拒绝初始化
```

密码通过子进程环境 `MYSQL_PWD` 传入，避免出现在mysql命令行参数里。连接使用utf8mb4，SQL主文件也声明UTF-8兼容字符集。

主SQL创建六张表、demo/admin账号和五本图书。第二份SQL通过 `WHERE NOT EXISTS` 按演示ISBN增加一本微服务图书；它可重复执行且不更新已有条目。主初始化脚本整体则不是可无限重跑的幂等迁移工具：只要已有表就拒绝，防止误覆盖。

脚本没有把全部DDL包成可回滚数据库迁移。若中途失败且留下部分表，下次会因已有表而拒绝；这时需要先检查失败原因和目标库状况，不能直接反复运行就期待自动修复。

### 12.4 数据库连接配置有两套入口

初始化脚本用 `DB_HOST`、`DB_PORT`、`DB_USERNAME`、`DB_PASSWORD` 调mysql。后端的数据库地址主要由 `DB_URL` 决定。

因此只给初始化脚本设置远程DB_HOST，不会自动改写后端JDBC URL。远程或非默认端口环境要同时配置DB_URL；数据库名也应与SQL实际创建的 `bookstore_assignment4` 一致。

## 13. 自己实际启动和演示的顺序

下面命令在**内层工程根目录**执行。若当前终端还在整个homework目录，先进入：

```powershell
Set-Location .\assignment4\assignment4
```

如果当前已经在外层assignment4，只需再进入一层assignment4。避免靠反复拼接同名目录碰运气，先确认能看到 `bookstore-backend` 和 `scripts`。

### 13.1 首次准备环境和数据库

环境需要JDK21、Maven、MySQL、Node/npm和Python。Playwright仅用于浏览器验证和截图，不是书店服务本身的运行依赖。

```powershell
# 在没有工作区便捷JDK时，填入自己的实际安装目录。
$env:JAVA_HOME = '你的JDK21安装目录'
$env:DB_PASSWORD = '你的MySQL密码'
python scripts/init-db.py
```

数据库已有表时停止是预期保护，不代表登录或JWT有问题。已经初始化过的环境无需每次启动都跑init-db。

### 13.2 两个终端启动前后端

后端终端：

```powershell
./scripts/start-backend.ps1
```

前端终端同样进入工程根目录后执行：

```powershell
./scripts/start-frontend.ps1
```

后端脚本调用 `mvn spring-boot:run`；前端脚本先 `npm ci --no-audit --no-fund`，再 `npm run dev`。前端默认在 `http://127.0.0.1:5173`，后端默认8080。

演示账号为SQL中的 `demo / 123456` 和 `admin / admin123`，它们是课程演示数据。

### 13.3 最短的认证与线程演示

```powershell
# 第一步：不携带Token，应该是真实HTTP401。
curl.exe -i http://localhost:8080/api/books/1

# 第二步：登录。密码正确应返回JWT。
$login = Invoke-RestMethod -Method Post `
  -Uri http://localhost:8080/api/v1/users/login `
  -ContentType 'application/json' `
  -Body '{"username":"demo","password":"123456"}'
$token = $login.data.accessToken

# 第三步：同一个图书接口携带Token，应为200和真实图书JSON。
curl.exe -i -H "Authorization: Bearer $token" http://localhost:8080/api/books/1

# 第四步：确认当前请求使用虚拟线程、没有关联Session。
Invoke-RestMethod -Uri http://localhost:8080/api/v1/runtime `
  -Headers @{ Authorization = "Bearer $token" }

# 第五步：身份有效但图书不存在，应为404。
curl.exe -i -H "Authorization: Bearer $token" http://localhost:8080/api/books/999999

# 第六步：普通用户访问管理员订单接口，应为403。
curl.exe -i -H "Authorization: Bearer $token" http://localhost:8080/api/v1/admin/orders
```

PowerShell这里明确用 `curl.exe`，输出中能直接看到HTTP状态码和响应头。浏览器UI演示则可登录demo、打开 `/books/1`，随后用admin打开管理页面。

### 13.4 自动验证命令与前提

| 命令 | 需要什么已经可用 | 输出或效果 |
| --- | --- | --- |
| `./scripts/test-backend.ps1` | JDK21、Maven及所需依赖 | 运行JUnit/H2/嵌入式Tomcat测试 |
| `python scripts/verify-http.py` | 已初始化MySQL、运行中的后端 | 重写HTTP验证JSON并输出并发汇总 |
| `npm run build`，在前端目录执行 | 已安装前端依赖 | 生成dist生产构建 |
| `python scripts/capture-evidence.py` | 后端、Playwright、浏览器 | 重写截图01/02及浏览器JSON |
| `python scripts/verify-frontend.py` | 前后端、Playwright、浏览器 | 重写截图03和前端验证JSON |
| `python scripts/check-submission.py` | 独立提交目录已存在 | 只读检查提交范围 |

本次报告没有执行表中的服务测试或重生成证据。以后自己运行时，verify与capture脚本会覆盖对应结果文件，要区分新旧运行时间。

需要浏览器脚本时：

```powershell
python -m pip install playwright
python scripts/verify-frontend.py
```

默认选择已安装的Edge；也可用 `--browser-channel chrome`。没有这两种浏览器时，先 `python -m playwright install chromium`，再使用 `--browser-channel chromium`。

## 14. 自动测试到底验证了哪些事情

### 14.1 26项测试的组成

已有 `docs/backend-test-summary.txt` 记录26项全部通过，失败、错误、跳过均为0。计数按JUnit测试方法，不是按assert语句数量。

| 测试类 | 方法数 | 主要覆盖 |
| --- | --- | --- |
| `AssistantServiceTest` | 2 | 原Agent流程 |
| `BookstoreToolServiceTest` | 4 | 原书目工具 |
| `DeepSeekClientTest` | 2 | 原模型客户端限制与处理 |
| `GuideToolServiceTest` | 2 | 原导购工具 |
| `PolicyIndexTest` | 2 | 原政策索引 |
| `ToolSchemasTest` | 1 | 原工具Schema |
| `UserServiceImplTest` | 3 | 原注册、重复用户和错误密码逻辑 |
| `JwtServiceTest` | 4 | 新JWT单元测试 |
| `StatelessHttpIntegrationTest` | 6 | 新真实HTTP集成测试 |
| 合计 | 26 | 原有16项，加新增10项 |

测试摘要里的“全部通过”是现有运行结果，本次源码阅读能够确认这些测试方法及其断言存在，但不是一次新的 `mvn test` 结果。

### 14.2 JwtServiceTest四个方法各做什么

| 测试方法 | 输入与判断 | 防止哪种错误实现 |
| --- | --- | --- |
| `generatedTokenCarriesVerifiedIdentity` | 给id=7的用户签发并验证，结果等于预期Principal | Token虽生成但不能正确还原身份 |
| `rejectsTamperedSignatureAndWrongSigningKey` | 修改签名首字符、换签名密钥 | 只解码不验签、没有绑定签名密钥 |
| `rejectsExpiredWrongIssuerMissingExpiryAndMalformedTokens` | 过期、错误issuer、没有exp、乱码Token | 接受无效时间或错误来源的凭证 |
| `refusesWeakSecretAndInvalidLifetime` | 过短密钥、TTL=0 | 服务带不符合要求的配置启动 |

测试里的固定Base64密钥仅用于隔离测试环境，不是运行服务的真实密钥。测试名覆盖的是一组场景，一个方法里可以包含多条断言。

### 14.3 为什么用真实嵌入式Tomcat和随机端口

集成测试使用：

```java
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, ...)
```

再用Java `HttpClient` 发送真实HTTP请求，经过实际Servlet过滤链和Tomcat请求线程。这样检查 `X-Thread-Virtual` 和runtime时，观察对象确实是容器处理请求的线程。

如果仅用MockMvc模拟Controller调用，通常不能凭执行测试的线程类型证明实际Tomcat的请求线程已切换。本项目测试注释也明确解释了为什么采用真实Socket。

测试数据库是 `jdbc:h2:mem:assignment4;MODE=MySQL;DB_CLOSE_DELAY=-1`，Hibernate在测试里使用create-drop，创建reader、admin和一本测试图书。测试覆盖JWT secret与issuer，模拟等待改为50 ms，并填入不会用于真实模型调用的AI配置。因此这组测试不操作MySQL业务数据，也不会产生真实大模型调用费用。

H2的MySQL模式仍不等于真实MySQL行为完全一致，所以另有独立MySQL HTTP验证。

### 14.4 六个HTTP测试方法怎样分工

| 测试 | 核心断言 |
| --- | --- |
| 缺失及无效Token | 缺失、乱码、篡改、过期、错误issuer均401；错误密码登录401；错误JSON中success=false且有Bearer挑战头 |
| 图书查询 | 有效Token返回图书200；检查虚拟线程头与无Set-Cookie；版本化、旧路径兼容；不存在图书404 |
| 无Session | runtime为virtual=true、sessionCreated=false、认证用户正确；仅带假JSESSIONID仍401 |
| 权限和归属 | 普通用户访问管理接口403，访问他人购物车403，自己的订单200，管理员专用订单接口200 |
| CORS | 不带Token的PATCH预检200并允许来源；真实跨域401也含允许来源头 |
| 并发 | 客户端提交40个HTTP任务，每个响应200且X-Thread-Virtual=true |

并发测试里的客户端也使用 `Executors.newVirtualThreadPerTaskExecutor()` 发任务。这只是客户端发请求的方式；服务端是否使用虚拟线程，仍通过后端响应头独立检查。

这些测试很有针对性，但不是完整生产压测或业务端到端回归。例如代码中禁用账号会导致后续登录失败，是可以直接读到的行为；新增JWT测试没有对所有用户状态变化逐一增加独立测试方法。

## 15. HTTP记录、截图和性能数字应该怎样读

### 15.1 独立HTTP脚本的执行过程

`verify-http.py` 使用Python标准库：

1. 登录demo，取到Token，并检查登录没有Set-Cookie。
2. 执行缺失、畸形、错误方案、篡改签名、仅Cookie等失败场景。
3. 能取得本机JWT密钥时，构造签名正确但过期、issuer错误、缺exp的测试Token。
4. 检查正常图书、两种兼容路径、404、runtime、权限与资源归属。
5. 登录admin，检查管理员订单读取。
6. 执行CORS预检。
7. 预热一次详情请求，用客户端线程池发默认100个请求。
8. 将安全选取的响应头、响应体、耗时和汇总写入 `docs/http-verification.json`。

已有JSON包含19个case且都通过，生成时间为2026-10-09 08:20:30左右，时区+08:00。

### 15.2 为什么过期Token测试需要签名正确

如果随意伪造一串“已过期Token”，服务端可能在验签阶段就拒绝，不能证明过期校验起作用。因此脚本在能读取已知开发密钥时，分别签出“签名正确，但exp已过期”“签名正确，但issuer错误”“签名正确，但没有exp”的凭证。

如果无法读取密钥，这三类case会被跳过并写入notes，由Maven单元测试覆盖。因而“脚本打印allPassed”也要结合实际case清单看，不能保证换一台机器运行仍有19个case。

脚本不把成功登录响应的accessToken持久化进验证记录。完整凭证只在进程内用于随后请求。

### 15.3 100并发的已有结果

| 指标 | 已有记录值 |
| --- | --- |
| 请求数 | 100 |
| 客户端并发上限 | 100 |
| HTTP200数量 | 100 |
| 报告虚拟线程的响应数 | 100 |
| 不同请求线程名数量 | 100 |
| 带Session Cookie的响应数 | 0 |
| 批次总耗时 | 0.264秒 |
| 批次请求速率 | 378.19次/秒 |
| 单请求P50 | 229.43 ms |
| 单请求P95 | 244.68 ms |

这些数字与默认200 ms模拟等待是相容的：多个请求的等待可以重叠，所以100个请求的总耗时不必等于100×200 ms。单请求P50约229 ms，也没有出现“虚拟线程把200 ms的sleep省掉”的情况。

`requestsPerSecond` 是本次请求数除以本次批次时间。它是一次短批次的派生指标，没有长期稳定性、硬件对照、逐步升压或平台线程组对照，不能称为系统最大QPS，也不能计算出虚拟线程比原方案快多少倍。

不同线程名数量用于观察处理方式，真正的类型依据仍是 `isVirtual()`；仅凭100个名字，也不能断言某个时刻有100个CPU任务同时执行。

### 15.4 浏览器截图是怎样产生的

`capture-evidence.py` 启动一个临时本地静态文档服务，Playwright用无头浏览器打开 `docs/verification.html`。页面通过fetch真实请求后端：

```text
不带Token查书 → 检查401
  → 登录获取真实JWT
  → 带Token查同一本书 → 检查200和id
  → 请求runtime → 检查virtual和Session
  → Promise.all发40次详情查询 → 检查全200且虚拟线程
  → 页面标记完成与通过
  → 脚本才截图并写JSON
```

HTML只负责排版和发请求，没有把固定的401、200和图书响应写死成验收结果。页面中的Authorization值隐藏；截图是白底等宽请求与响应文本。

| 图片 | 内容 | 查看 |
| --- | --- | --- |
| `01-authentication.png` | 同一图书接口先401、后200和数据库图书 | 认证截图（请在本机重新运行验证脚本生成） |
| `02-virtual-threads.png` | Java版本、virtual=true、Session检查、40次请求结果 | 线程截图（请在本机重新运行验证脚本生成） |
| `03-frontend.png` | 原React书店带认证后的图书详情页面 | 前端截图（请在本机重新运行验证脚本生成） |

截图01的作用最直接对应评分项E。它证明一次实际受保护接口交互，同时需要源码和测试来支撑“所有API如何被过滤”等更广泛结论。

### 15.5 为什么浏览器40次请求用了约8.5秒

已有 `browser-verification.json` 记录40次200、40次虚拟线程响应，总耗时8467 ms。虽然页面用 `Promise.all` 同时提交fetch，但提交时间相近不代表所有请求都同时到达服务端；浏览器连接、调度以及同地址相同请求的处理都会影响实际发送。

现有记录没有网络时间线，不能确定这次8.5秒具体由哪一个客户端因素造成。可以确认的是：这组截图验证40次结果和线程类型；讨论100客户端并发时，应引用独立Python记录，不能把两种客户端的耗时直接当作服务端性能对照。

### 15.6 前端六项检查比单张截图多验证了什么

`verify-frontend.py` 的流程覆盖：

1. 未登录访问 `/books` 会跳到login。
2. demo登录后，图书列表请求含Authorization且浏览器上下文没有Cookie。
3. 图书详情展示真实后端标题，并生成截图03。
4. 在资料页保存本地地址，Token字符串前后保持一致。
5. 手动把localStorage中的Token改成无效值，下一次请求得到401，凭证被清理并跳转login。
6. admin登录后可打开订单管理页面。

第五步尤其能区分“页面只是检查本地有没有字符串”和“后端确实验证了凭证”。当前记录显示六项通过，时间为2026-10-09 08:22左右。

前端构建摘要另外记录Vite构建成功；它出现过单个JavaScript块较大的提示。构建通过证明代码可以打包，不表示做过拆包优化或所有页面都跑过浏览器回归。

### 15.7 各种证据的边界

| 证据 | 可以支持的判断 | 不足以单独证明 |
| --- | --- | --- |
| Java21和虚拟线程配置 | 工程启用了相关能力 | 运行时每个容器实际采用了它 |
| 当前线程isVirtual | 该请求执行点使用虚拟线程 | 数据库或所有后台任务也使用虚拟线程 |
| runtime无Session、无Set-Cookie、Cookie不能认证 | 被测路径不依赖Session认证 | 未来新增代码永远不会创建Session |
| JWT单元与HTTP测试 | 被覆盖的生成、验签、过期、权限行为正确 | 完整身份平台能力 |
| 100次详情请求 | 当次并发读请求成功且线程类型符合预期 | 生产吞吐上限、并发交易正确性 |
| 浏览器检查 | 被测前端认证流程正常 | 全部页面、全部浏览器兼容 |
| 提交检查脚本 | 文件名与目录范围符合其规则 | 对任意文件内容的完整密钥审计 |

## 16. 开发目录怎样变成提交材料

### 16.1 prepare-submission.py做了什么

脚本默认创建外层的 `private-submission-4/`，并把内容整理为：

```text
private-submission-4/
├── 评分标准完成情况.md
└── assignment4/
    ├── bookstore-backend/
    ├── bookstore-frontend/
    ├── database/
    ├── scripts/
    ├── docs/
    ├── .gitignore
    └── README.md
```

它复制四个源码/脚本目录，按明确清单复制JSON、摘要、验证HTML和三张截图；评分说明放外层并修正链接。运行README也重新整理成提交目录的使用说明。

排除内容包括 `target`、`node_modules`、`dist`、Git和Python缓存、JAR、class、ZIP以及已知凭证文件。原来的个人《详细实现说明》不会复制。

脚本拒绝输出到开发目录内部，也拒绝覆盖已有输出目录。若开发目录更新后需要再次整理，可显式使用一个新的输出位置：

```powershell
```

它只整理目录，**没有创建ZIP**。最后压缩独立提交目录是后续动作，不应把整理脚本执行成功说成“已经生成新的压缩包”。

### 16.2 check-submission.py检查到什么程度

脚本只读扫描指定提交根目录，检查必要评分说明、README、截图01/02、HTTP记录、后端测试摘要存在，并拒绝已知依赖目录、构建产物、二进制后缀和凭证文件名。

它没有逐文件解析全部Markdown链接，没有检测任意自定义文件里是否意外写入密钥，也没有重新跑应用测试。`docs/submission-check.txt` 还记录过链接、脚本语法和实际凭证未进入交付的更广泛检查，但这些不能都归给这个简短脚本。

重新运行它时要明确检查目标：内层开发工程调用默认会选同级独立提交目录；提交工程内部调用会按目录布局选择提交外层。需要检查某份新材料时，用 `--root` 最清楚。

### 16.3 评分文档与个人报告的用途不同

[评分标准完成情况](评分标准完成情况.md)方便教师按A—E找证据；[README](README.md)方便运行；[原详细实现说明](详细实现说明.md)保留原工作整理。本报告用来让你理解方法内部逻辑、关联文件和证据边界，因此放在外层个人阅读位置。

## 17. 常见问题从哪一层排查

| 现象 | 常见原因 | 优先检查 |
| --- | --- | --- |
| Java版本检查直接失败 | 未使用JDK21，或PATH/JAVA_HOME不符合预期 | `java -version`、common.ps1中的工作区JDK覆盖逻辑 |
| Maven报告release 21不支持 | Maven实际使用旧JDK | `mvn -version`中的Java路径与版本 |
| 启动提示JWT_SECRET配置或密钥错误 | 绕过启动脚本、值不是合法Base64、解码后过短 | common.ps1和JwtService构造函数 |
| MySQL连接失败 | 密码、端口或DB_URL错误 | 后端启动日志、数据库是否可连接 |
| 报表不存在 | 没初始化，或后端连了另一个库 | init-db与DB_URL是否指向同一库 |
| 初始化提示数据库已有表 | 防覆盖保护触发 | 目标库是否已可用，或上次是否部分失败 |
| 图书接口401 | 没有Bearer头、Token过期/损坏、密钥改变 | 先重新登录，再检查实际网络请求头 |
| 重新登录后正常，旧Token都失效 | JWT_SECRET发生变化 | 环境变量和外部密钥文件是否换了 |
| 登录错误直接返回401 | 密码错误、账号不存在或已禁用 | 登录响应message和SQL演示账号 |
| 页面能看到管理按钮，但接口403 | 本地用户对象和签名角色不一致 | JWT中的后端角色，不依赖前端role显示 |
| 管理员访问别人的个人路径403 | 当前归属规则也约束管理员 | 改用对应admin业务接口 |
| 图书详情404 | 数据库中无这个id | 先查列表确认图书是否存在 |
| 浏览器报跨域，但命令行能请求 | 来源不允许或过滤器顺序/响应头有问题 | CORS配置、OPTIONS与实际401的响应头 |
| 前端一直请求旧端口 | VITE_API_BASE_URL未更新或Vite未重启 | 浏览器Network中的完整URL |
| runtime virtual=false | 启动了旧服务、用错配置或容器 | 当前端口进程、JDK和运行配置 |
| 图书显示占位封面 | SQL引用的JPG未提供 | 当前实现的预期回退行为 |
| AI失败，但查书和登录正常 | 模型凭证、网络或外部服务问题 | AI配置与错误响应，独立于JWT基本演示 |
| 截图脚本找不到浏览器 | 没有指定通道对应的Edge/Chrome/Chromium | 安装浏览器或调整browser-channel |
| prepare脚本说输出已存在 | 默认拒绝覆盖 | 使用新的--output，不反复覆盖旧提交 |

排查时先确认请求有没有到正确的后端实例，再按“浏览器请求→CORS→JWT→Controller→Service→数据库”定位。HTTP401、403和404已经提供不同层次的线索，不必一开始就重建数据库。

## 18. 如果要继续改代码，应该从哪里读和改

### 18.1 推荐阅读顺序

| 顺序 | 文件 | 这一遍阅读要回答的问题 |
| --- | --- | --- |
| 1 | `pom.xml`、`application.properties` | 使用什么Java、Boot、依赖、数据库和开关 |
| 2 | `UserController`、`LoginResponse`、`UserServiceImpl.login` | 用户怎样通过登录拿到JWT |
| 3 | `JwtService` | 密钥从哪来，如何签发、验证和检查声明 |
| 4 | `AuthenticationConfig`、`JwtAuthenticationFilter` | 哪些请求先被拦截，为什么401/403 |
| 5 | `CorsConfig` | 浏览器如何先完成预检并读到错误 |
| 6 | `BookController`、`RuntimeController` | 认证后的请求在哪等待、怎样取证 |
| 7 | `authService`、`api.js`、`LoginPage` | 浏览器怎样维护凭证并发送请求 |
| 8 | 两个security测试类 | 对上面的理解如何由断言验证 |
| 9 | `verify-http.py`、`verification.html` | 测试记录与截图如何重新生成 |
| 10 | 提交整理与检查脚本 | 哪份代码和证据真正进入交付 |

### 18.2 常见修改会涉及哪些位置

| 想做的修改 | 应关注的位置 |
| --- | --- |
| 改详情等待时间 | BOOK_QUERY_DELAY_MS，无需修改业务源码 |
| 改Token有效期 | JWT_TTL_SECONDS；前端由登录expiresIn跟随计算 |
| 新增公开API | Controller映射，以及过滤器里精确的方法/路径放行规则 |
| 新增管理员API | 现有admin路径前缀可复用；非该前缀需要补授权规则 |
| 新增个人资源API | 对应Controller与USER_RESOURCE归属规则，必要时Service校验 |
| 修改登录响应字段 | LoginResponse、UserController、userService、LoginPage一起检查 |
| 部署到非本机前端域名 | CORS来源配置与前端API地址 |
| 多实例验证同一个Token | 各实例一致的JWT密钥、issuer、有效运行环境和共享业务数据 |
| 立即撤销某个Token | 当前没有此功能；需设计吊销或额外账户版本检查 |
| 让资料修改真正落库 | 新增后端更新接口、权限校验与前端调用，不能只改localStorage |

当前授权采用硬编码路径规则，新增接口时应同时考虑它是否落在已有规则里。例如新增另一个用户资源名称，原正则不会自动理解它的归属含义。现有测试覆盖的是当前路由，不能自动保护未来所有设计。

### 18.3 已完成能力与尚未实现的能力

| 项目 | 当前情况 | 对理解系统的影响 |
| --- | --- | --- |
| JWT access token | 已实现，默认1小时 | 每个请求独立验签 |
| refresh token | 未实现 | 到期后需要重新登录 |
| 单Token吊销/黑名单 | 未实现 | 浏览器退出不使已复制的Token立刻失效 |
| 禁用账号 | 保留，禁止之后登录 | 已签发Token不因禁用立刻撤销 |
| 角色变更即时生效 | 未加逐请求数据库角色复查 | Token角色在有效期内是签发时快照 |
| Session认证 | 本实现不使用 | Cookie不能替代Bearer凭证 |
| 密码哈希升级 | 未实现，沿用演示数据 | 不应描述为完整生产账户系统 |
| 前端资料保存到数据库 | 未实现 | 资料编辑只是本地显示更新 |
| 多实例实际部署与压测 | 未提供 | 可解释架构适用性，不能声称已完成云部署 |
| 读取接口并发验证 | 已有100请求记录 | 结论限定在该次读请求测试 |

Token保存在localStorage意味着页面脚本能够读取它；当前工程没有另外实现HttpOnly Cookie认证或完整浏览器凭证防护方案。说明这个事实是为了界定当前实现，不代表把它改成Cookie就能不做其他设计。

## 19. 你自己讲解时，可以怎样回答关键问题

### 19.1 “作业4最核心的两项改动是什么？”

后端切换到Java21并由Boot配置启用Tomcat虚拟线程，详情查询加入可配置阻塞等待；账号登录成功后签发HS256 JWT，所有API通过过滤器验签和授权，每次请求独立恢复身份。

### 19.2 “怎么证明虚拟线程处理的是Web请求？”

过滤器和runtime Controller都在真实请求里读取 `Thread.currentThread().isVirtual()`。集成测试用真实嵌入式Tomcat和Socket请求，独立HTTP脚本与浏览器记录也检查结果，不只是源码写了开关。

### 19.3 “为什么不直接在Controller里new一个虚拟线程？”

题目关注Web请求的执行方式。项目通过容器请求调度配置完成改造，Controller按原同步业务链执行；只启动一个额外线程而不验证实际请求线程，不能清楚证明请求处理已经切换。

### 19.4 “JWT为什么叫无状态，数据库明明还在？”

JWT验签不需要某个实例保存上次登录会话，身份依据随请求携带。账号、书目、购物车、订单属于业务数据，持久化这些数据与认证无状态不冲突。

### 19.5 “前端有用户对象，为什么还需要JWT？”

本地用户对象可以被修改，主要用于展示和页面跳转。后端信任的是经过密钥验签的Token，不是浏览器自报的id和role；没有Token或签名不符都401。

### 19.6 “拿到有效Token就能访问所有资源吗？”

不能。普通用户访问admin路径403；个人资源路径的userId还必须等于JWT的sub。当前管理员也按个人归属规则访问自己的个人路径，查看全部订单走专用admin接口。

### 19.7 “退出登录以后Token是不是立即作废？”

当前只是清除浏览器中的凭证，没有服务端吊销。因此已复制的Token在过期前仍可能使用。禁用账户也主要阻止后续登录，当前过滤器不会每次重新查询enabled。

### 19.8 “为什么过滤器已经校验用户，还要Service检查购物车条目？”

过滤器解决“这个登录用户能否访问这个userId下的资源”。Service继续解决“传入的条目或订单是否真的属于相应业务对象”。不同层次的资源归属不能只靠页面隐藏按钮保证。

### 19.9 “为什么CORS排在JWT前面？”

浏览器需要先通过不带JWT的OPTIONS预检；实际请求得到401时也需要跨域头，JavaScript才读得到状态并执行统一退出。当前通过显式注册顺序和真实HTTP断言保障这条路径。

### 19.10 “100个请求0.264秒意味着性能提升多少？”

它说明这次带200 ms模拟等待的批次请求可以重叠完成，全部返回200并报告虚拟线程。没有相同条件的平台线程对照、长期升压和多轮统计，无法得出性能倍数或最大QPS。

### 19.11 “26项测试是不是26种HTTP请求？”

不是。26是JUnit测试方法总数，其中很多是原AI和用户Service测试；新增JWT单元4项、HTTP集成6项。另一个Python脚本的已有记录包含19个HTTP场景，两个数字不能混用。

### 19.12 “这次是不是把原来的书店和AI都重做了？”

没有。对照保留源码，业务Service、Repository、Entity和AI核心实现都沿用作业3。主要改动是Java版本与请求执行配置、JWT请求入口和前端凭证管理，再加上复现、验证和提交整理材料。

## 20. 本报告对应的本地材料入口

| 材料 | 路径 |
| --- | --- |
| 本次题目 | [作业4.pdf](../../assignments/assignment04.pdf) |
| 开发运行说明 | [README.md](README.md) |
| 原个人工作说明 | [详细实现说明.md](详细实现说明.md) |
| 开发目录评分对应 | [评分标准完成情况.md](评分标准完成情况.md) |
| 实际提交目录评分对应 | [提交评分说明](评分标准完成情况.md) |
| 后端26项测试摘要 | [backend-test-summary.txt](docs/backend-test-summary.txt) |
| 真实MySQL HTTP记录 | [http-verification.json](docs/http-verification.json) |
| 浏览器401/200与线程记录 | [browser-verification.json](docs/browser-verification.json) |
| 原前端六项流程记录 | [frontend-verification.json](docs/frontend-verification.json) |
| 前端构建摘要 | [frontend-build-summary.txt](docs/frontend-build-summary.txt) |
| 保留AI助手调用记录 | [assistant-verification.json](docs/assistant-verification.json) |
| 可重新请求后端的截图页面 | [verification.html](docs/verification.html) |

阅读时可用第4节的完整请求链串起源码，再用第14—15节核对测试断言和历史结果。这样你能分别说明实现机制、可复现步骤与已有验证结论。
