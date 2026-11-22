# lz-java-interface

## 重新编译
mvn clean compile

## 启动
mvn spring-boot:run

## 打包项目（生成普通JAR）
mvn package

## 获取本机IP地址  连接 Wi-Fi 时
ipconfig getifaddr en0

# 目录
src
└── main
    ├── java
    │   └── com
    │       └── example
    │           └── lz_java_test
    │               ├── config
    │               ├── controller     ← 接口层（Controller）
    │               ├── model
    │               ├── repository
    │               ├── service        ← 业务层（Service）
    │               ├── dto            ← 请求/响应参数对象 ⭐
    │               ├── websocket
    │               └── JavaTestApplication.java
    └── resources
        └── data
            └── threeBody
                ├── threeBody1.json
                ├── threeBody2.json
                └── threeBody3.json

## 待办事项（TODO）

- [ ] 优化小说数据获取：`getNovelList`(unsheathed) / `getUnsheathedChapterContent` 目前会顺序下载并完整解析所有卷文件（含章节正文 content），仅用于返回列表或查找章节，耗时长。改为读取轻量目录索引文件（不含 content），避免下载完整正文。
- [ ] 对齐 `app.data.base-url`：线上实际使用 `https://www.greedywolfpersonal.top:52772/static/text/`，仓库当前为 `http://103.236.89.43:52772/static/text/`（该端口为 HTTPS，HTTP 会被拒绝），需同步。