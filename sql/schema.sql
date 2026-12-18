-- ============================================================
-- LIGHT STUDIO 摄影工作室管理系统 · MySQL 建库建表脚本
-- 由原 Flask + SQLAlchemy + SQLite 版本迁移而来
-- 执行：mysql -uroot -p < sql/schema.sql
-- ============================================================

create database if not exists lightstudio default character set utf8mb4 collate utf8mb4_general_ci;
use lightstudio;

-- 1. 门店
create table if not exists store (
    id   int auto_increment primary key,
    name varchar(120) not null unique
) engine = InnoDB default charset = utf8mb4;

-- 2. 用户（客户/客服/管理员/修图师/摄影师）
create table if not exists user (
    id              int auto_increment primary key,
    username        varchar(80)  not null unique,
    display_name    varchar(120) not null,
    password_hash   varchar(255) not null,
    role            varchar(20)  not null,
    store_id        int          not null,
    active          tinyint(1)   not null default 1,
    guide_completed tinyint(1)   not null default 0,
    key ix_user_store (store_id),
    constraint fk_user_store foreign key (store_id) references store (id)
) engine = InnoDB default charset = utf8mb4;

-- 3. 套餐
create table if not exists package (
    id            int auto_increment primary key,
    store_id      int          not null,
    name          varchar(120) not null,
    price         int          not null,
    retouch_quota int          not null,
    raw_included  tinyint(1)   not null default 0,
    description   text         not null,
    active        tinyint(1)   not null default 1,
    key ix_package_store (store_id),
    unique key uq_package_store_name (store_id, name),
    constraint fk_package_store foreign key (store_id) references store (id)
) engine = InnoDB default charset = utf8mb4;

-- 4. 订单
create table if not exists orders (
    id                   int auto_increment primary key,
    code                 varchar(40) not null unique,
    store_id             int         not null,
    customer_id          int         not null,
    package_id           int,
    package_name         varchar(120) not null,
    package_price        int          not null,
    retouch_quota        int          not null,
    raw_included         tinyint(1)   not null,
    package_description  text         not null,
    appointment_status   varchar(24)  not null default 'active',
    appointment_note     text         not null,
    appointment_at       datetime,
    stage                varchar(40)  not null default '待首款',
    customer_service_id  int,
    photographer_id      int,
    retoucher_id         int,
    album_password_hash  varchar(255),
    album_password_code  varchar(8),
    album_password_used  tinyint(1)   not null default 0,
    selection_locked     tinyint(1)   not null default 0,
    closed               tinyint(1)   not null default 0,
    created_at           datetime     not null,
    version_id           int          not null default 1,
    key ix_order_store (store_id),
    key ix_order_customer (customer_id),
    key ix_order_stage (stage),
    key ix_order_closed (closed),
    key ix_order_appointment (appointment_at),
    constraint fk_order_store foreign key (store_id) references store (id),
    constraint fk_order_customer foreign key (customer_id) references user (id)
) engine = InnoDB default charset = utf8mb4;

-- 5. 三笔款项
create table if not exists payment (
    id           int auto_increment primary key,
    order_id     int         not null,
    `sequence`   int         not null,
    amount       int         not null default 0,
    status       varchar(20) not null default 'pending',
    paid_at      datetime,
    confirmed_by int,
    channel      varchar(30) default 'offline',
    provider_ref varchar(120),
    version_id   int         not null default 1,
    key ix_payment_order (order_id),
    unique key uq_payment_order_sequence (order_id, `sequence`),
    constraint fk_payment_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;

-- 6. 照片（固定编号 + 多版本）
create table if not exists photo (
    id            int auto_increment primary key,
    order_id      int          not null,
    code          varchar(60)  not null,
    original_path varchar(500),
    sha256        varchar(64),
    created_at    datetime     not null,
    deleted_at    datetime,
    key ix_photo_order (order_id),
    unique key uq_photo_order_code (order_id, code),
    constraint fk_photo_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;

-- 7. 照片版本
create table if not exists photo_version (
    id                int auto_increment primary key,
    photo_id          int          not null,
    version_no        int          not null,
    kind              varchar(20)  not null,
    file_path         varchar(500) not null,
    sha256            varchar(64)  not null,
    uploaded_by       int,
    created_at        datetime     not null,
    source_version_id int,
    key ix_version_photo (photo_id),
    unique key uq_photo_version_no (photo_id, version_no),
    constraint fk_version_photo foreign key (photo_id) references photo (id)
) engine = InnoDB default charset = utf8mb4;

-- 8. 选片清单
create table if not exists selection_list (
    id         int auto_increment primary key,
    order_id   int         not null,
    revision   int         not null,
    status     varchar(20) not null default 'locked',
    reason     text,
    created_by int,
    created_at datetime    not null,
    key ix_selection_order (order_id),
    unique key uq_selection_order_revision (order_id, revision),
    constraint fk_selection_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;

create table if not exists selection_item (
    id           int auto_increment primary key,
    selection_id int not null,
    photo_id     int not null,
    key ix_item_selection (selection_id),
    unique key uq_selection_photo (selection_id, photo_id),
    constraint fk_item_selection foreign key (selection_id) references selection_list (id),
    constraint fk_item_photo foreign key (photo_id) references photo (id)
) engine = InnoDB default charset = utf8mb4;

-- 9. 照片批注
create table if not exists annotation (
    id         int auto_increment primary key,
    order_id   int         not null,
    photo_id   int         not null,
    version_id int         not null,
    kind       varchar(20) not null default 'text',
    body       text        not null,
    x          double,
    y          double,
    geometry   text,
    status     varchar(20) not null default 'pending',
    created_by int,
    created_at datetime    not null,
    key ix_annotation_order (order_id),
    constraint fk_annotation_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;

-- 10. 加购申请
create table if not exists addon_request (
    id              int auto_increment primary key,
    order_id        int         not null,
    requested_count int         not null,
    note            text,
    status          varchar(20) not null default 'pending',
    confirmed_by    int,
    created_at      datetime    not null,
    key ix_addon_order (order_id),
    constraint fk_addon_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;

-- 11. 交付批次
create table if not exists delivery_batch (
    id           int auto_increment primary key,
    order_id     int         not null,
    batch_no     int         not null,
    status       varchar(20) not null default 'confirmed',
    confirmed_by int,
    created_at   datetime    not null,
    key ix_batch_order (order_id),
    unique key uq_delivery_order_batch (order_id, batch_no),
    constraint fk_batch_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;

create table if not exists delivery_item (
    id         int auto_increment primary key,
    batch_id   int not null,
    photo_id   int not null,
    version_id int not null,
    key ix_delivery_batch (batch_id),
    unique key uq_delivery_batch_photo (batch_id, photo_id),
    constraint fk_delivery_batch foreign key (batch_id) references delivery_batch (id)
) engine = InnoDB default charset = utf8mb4;

-- 12. 操作日志
create table if not exists activity_log (
    id             int auto_increment primary key,
    order_id       int,
    actor_id       int          not null,
    actor_role     varchar(20)  not null,
    actor_username varchar(80)  not null,
    action         varchar(80)  not null,
    target         varchar(180),
    detail         text,
    result         varchar(20)  not null default 'success',
    http_status    int,
    ip_address     varchar(64),
    created_at     datetime     not null,
    key ix_log_order (order_id),
    key ix_log_actor (actor_id),
    key ix_log_action (action),
    key ix_log_created (created_at),
    key ix_log_filter (actor_role, actor_username, action, created_at)
) engine = InnoDB default charset = utf8mb4;

-- 13. 工作任务
create table if not exists work_task (
    id          int auto_increment primary key,
    store_id    int          not null,
    order_id    int,
    assigned_to int          not null,
    created_by  int          not null,
    title       varchar(160) not null,
    description text,
    due_at      datetime,
    status      varchar(20)  not null default 'todo',
    created_at  datetime     not null,
    key ix_task_store (store_id),
    key ix_task_assignee (assigned_to),
    key ix_task_due (due_at),
    key ix_task_status (status),
    constraint fk_task_store foreign key (store_id) references store (id)
) engine = InnoDB default charset = utf8mb4;

-- 14. 站内消息
create table if not exists message (
    id           int auto_increment primary key,
    order_id     int      not null,
    sender_id    int      not null,
    recipient_id int      not null,
    body         text     not null,
    created_at   datetime not null,
    read_at      datetime,
    key ix_message_order (order_id),
    constraint fk_message_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;

-- 15. 返修申请
create table if not exists revision_request (
    id          int auto_increment primary key,
    order_id    int         not null,
    photo_id    int         not null,
    version_id  int         not null,
    customer_id int         not null,
    body        text        not null,
    status      varchar(20) not null default 'pending',
    created_at  datetime    not null,
    updated_at  datetime    not null,
    key ix_revision_order (order_id),
    constraint fk_revision_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;

-- 16. 客户验收（与付款状态相互独立）
create table if not exists customer_acceptance (
    id          int auto_increment primary key,
    order_id    int         not null unique,
    status      varchar(20) not null default 'pending',
    accepted_by int,
    accepted_at datetime,
    updated_at  datetime    not null,
    key ix_acceptance_order (order_id),
    constraint fk_acceptance_order foreign key (order_id) references orders (id)
) engine = InnoDB default charset = utf8mb4;
