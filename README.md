# LIGHT STUDIO 摄影工作室管理系统 · Java 版

原项目是 Flask + SQLAlchemy + SQLite + Jinja2 的 Python 全栈工程。本工程按课堂技术栈整体重写为 **Spring Boot + MyBatis + MySQL + Thymeleaf**，
**页面结构、样式、文案、class 名全部与原版一致**（同一份 `style.css` / `app.js`，模板逐段 1:1 迁移），只替换了后端语言与运行方式。

## 1. 技术栈对照

| 层次 | 原版（Python） | 现版（Java） |
| --- | --- | --- |
| Web 框架 | Flask 蓝图 `main` | Spring Boot 4.1.0 `@Controller` |
| 模板引擎 | Jinja2 | Thymeleaf 3（整页片段组合） |
| ORM / SQL | SQLAlchemy ORM | MyBatis 3 + 手写 XML 映射 |
| 数据库 | SQLite（`instance/studio.db`） | MySQL 8（库名 `lightstudio`） |
| 连接池 | — | Druid |
| 登录态 | Flask session（签名 cookie） | HttpSession + `StudioInterceptor` |
| 密码 | werkzeug（scrypt） | BCrypt（`spring-security-crypto`） |
| 权限 | `@login_required` / `@roles(...)` 装饰器 | 自定义 `@Roles` 注解 + 拦截器校验 |
| 审计日志 | `after_app_request` 钩子 | `HandlerInterceptor.afterCompletion` |
| 静态资源 | `app/static` | `src/main/resources/static`（访问路径 `/static/**`） |
| 启动 | `python run.py`（5000） | `java -jar`（8081） |

## 2. 目录结构

```
photostudio-java/
├── pom.xml
├── sql/schema.sql                     # MySQL 建库建表（18 张表）
├── src/main/java/cn/edu/hdu/photostudio/
│   ├── Main.java                      # 启动类 + @MapperScan
│   ├── config/WebConfig.java          # 拦截器注册、静态资源映射
│   ├── interceptor/StudioInterceptor.java   # 登录态、角色校验、flash、审计日志
│   ├── controller/
│   │   ├── AuthController.java        # 登录/退出/工作台/新手引导
│   │   ├── OrderController.java       # 订单创建、详情、人员、三笔款项、阶段、相册、预约、归档、套餐
│   │   ├── PhotoController.java       # 上传、批量上传、预览、原片/成片下载
│   │   ├── WorkflowController.java    # 选片、验收、批注、返修、加购、交付
│   │   └── AdminController.java       # 审计日志查询、工作任务、站内消息
│   ├── service/Support.java           # 公共业务：可见订单、款项判断、额度、日志
│   ├── service/SeedService.java       # 启动时写入演示门店/账号/套餐
│   ├── mapper/                        # 11 个 Mapper 接口
│   ├── pojo/                          # 18 个实体（含展示用 getter）
│   └── util/                          # SessionUtil、Roles、Passwords
├── src/main/resources/
│   ├── application.yaml
│   ├── mappers/*.xml                  # 11 个 MyBatis 映射文件
│   ├── static/style.css、app.js        # 与原版完全相同
│   └── templates/                     # base / login / dashboard / order / admin_logs
└── uploads/                           # 照片版本文件（等价 Flask 的 UPLOAD_FOLDER）
```

## 3. 运行步骤（macOS）

**前置**：JDK 25、Maven、MySQL 8（本机 3306）。

```bash
# 1) 建库建表
/usr/local/mysql/bin/mysql -uroot -p < sql/schema.sql

# 2) 按需修改数据库密码（默认 root/Bl19940923!）
vi src/main/resources/application.yaml

# 3) 打包启动（监听 8081，避免和 8080 上的另一个课程项目冲突）
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
/Users/briyannebao/apache-maven-3.9.16/bin/mvn -DskipTests package
$JAVA_HOME/bin/java -jar target/photostudio-0.0.1-SNAPSHOT.jar
```

浏览器打开 <http://localhost:8081/login>。

演示账号（密码统一 `Studio123!`）：

| 账号 | 角色 |
| --- | --- |
| admin | 管理员 |
| service | 客服 |
| retoucher | 修图师 |
| photographer | 摄影师 |
| customer1 / customer2 | 客户 |

首次启动会自动写入「总店」、6 个账号、2 个套餐（典藏写真 2980.00 元 / 12 张精修，轻享写真 1580.00 元 / 8 张精修）。

**重置演示数据**：

```bash
mysql -uroot -p -e "drop database lightstudio;"
mysql -uroot -p < sql/schema.sql
# 重启 jar，会重新 seed
```

## 4. 与原版保持一致的实现要点

- **页面零改动**：`base.html` 用 Thymeleaf 片段参数组合（`~{base :: page(~{::title}, ~{::#content})}`），输出结构与 Jinja 继承完全一致；`style.css`、`app.js`、Bootstrap/字体 CDN 全部沿用。验收时用脚本对比了渲染后的 DOM 骨架（标签 + class 序列），登录页、工作台、订单详情页与原版**逐节点相同**。
- **Jinja 表达式替换**：`selectattr`/`|length`/`strftime`/`'%.2f'`/字典映射等改为实体上的展示型 getter（`getPriceYuan`、`getAppointmentText`、`getAppointmentDashText`、`getKindLabel`、`getStatusLabel`、`getCreatedText` 等），模板里只做取值，不改变任何可见文案。
- **业务规则照搬**：三笔款项控制（首款→拍摄、二款→预览/选片/原片下载、尾款→成片下载）、8 位相册密码（仅管理员可见明文，库里存 BCrypt 哈希）、照片固定编号 + 多版本、选片清单 revision 递增与累计提交、管理员重开、点位批注归一化坐标、返修必须上传指定版本的新返修版本、客户验收独立于尾款、交付批次锁定版本、归档需「尾款 + 验收 + 最新批次 + 无未完成返修」、各角色订单可见性。
- **表名差异**：`order` 是 MySQL 保留字，表名改为 **`orders`**；`user`、`package`、`sequence` 用反引号包裹，字段名与语义不变。
- **简化说明（课程场景）**：CSRF 令牌仍在页面隐藏域渲染（保持页面结构一致），但服务端不做校验（原版用 Flask-WTF 校验）；密码算法由 scrypt 换成 BCrypt，旧 SQLite 密码哈希不通用，重建库后由 seed 重新生成。
- **需求调整（与原版不同的一处）**：客户视角下，**首款到账后「修改预约时间」和「撤销预约」两个表单都不再显示**，预约卡片只保留时间与状态；后端 `/orders/{id}/appointment/update` 与 `/orders/{id}/appointment/cancel` 同样会拒绝首款已付的订单（提示「请联系客服线下处理」），避免绕过前端直接提交。原版的做法是首款已付后仍可自助改期、撤销（撤销转成「待客服确认」的申请）。

## 5. 验收记录

```bash
# 结构对比（忽略空白与随机令牌后完全一致）
curl -s http://localhost:5001/login > f.html ; curl -s http://localhost:8081/login > j.html
# 结果：LOGIN PAGE IDENTICAL / ORDER DETAIL SKELETON IDENTICAL / DASHBOARD 仅差"登录成功"提示
```

完整业务链路已跑通（curl 接口验证 + 浏览器逐页操作）：

1. 管理员创建订单 → 摄影师上传 11 张样片 → 首款到账 → 进入拍摄 → 二款到账
2. 客户输入相册密码解锁 → 预览样片 → 提交选片清单（累计 2 张，额度 12 张）
3. 修图师上传精修版本 → 客户点「我已检查并确认」→ 验收通过
4. 尾款到账 → 管理员创建交付批次锁定版本 → 客户下载终版 → 管理员归档
5. 归档后客户仍可下载已交付照片；对已交付版本可发起售后返修
6. 任务分配、任务进度更新、站内消息、审计日志查询（含筛选）均正常；日志页可看到每个写操作自动落库

## 6. 常见问题

- **端口被占用**：`lsof -nP -iTCP:8081 -sTCP:LISTEN -t | xargs kill`
- **改完 jar 后必须重启进程**：运行中的 jar 被覆盖会导致 `NoClassDefFoundError`，先 kill 再 package。
- **上传目录**：默认 `./uploads`（相对启动目录），可在 `application.yaml` 的 `studio.upload-dir` 修改。
- **附件大小**：单文件 50MB、单次请求 200MB（`spring.servlet.multipart`）。
