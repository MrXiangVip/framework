# 好友星球互访（第一版）

每个 MQCHAT 身份对应一个持久化星球。MQCHAT 传递申请和批准信息，世界由房主电脑运行，无需部署独立游戏服务器，但仍需双方原有的 MQTT 聊天服务。

## 使用

1. 双方启动 MQCHAT、连接聊天服务并成为好友，同时打开风起山野。两台电脑须在局域网或可互通的虚拟局域网中。
2. 房主在游戏中按 **H** 开放星球。
3. 访客在 MQCHAT 的房主聊天页点击 **访问星球**，然后切回游戏。
4. 房主按 **Y** 批准或 **U** 拒绝当前申请。批准后访客游戏自动进入好友星球。
5. 双方能看到附近玩家移动。访客按 **B** 返回自己的星球，恢复进入前的位置和进度。断线也会自动返回。
6. 房主再次按 **H** 关闭访问。最多同时接待 4 位访客。

访客可以移动、奔跑、游泳、滑翔和攀爬，不能改变房主的战斗、解谜和任务存档。房主暂停时访客模拟也暂停；房主批准后请切回游戏。双方游戏和 MQCHAT 都必须保持运行，当前不会自动启动游戏。

## 网络范围

使用 IPv4 TCP 直连，没有公网 NAT 穿透、中继、离线访问或云端常驻世界。能收到聊天消息，不代表游戏端口可以互通。跨网络需先配置可互通的虚拟局域网及入站防火墙。

默认监听所有 IPv4 地址的随机端口，向好友提供局域网地址。可通过 JVM 参数固定端口或指定虚拟网卡地址：

```text
-Dframework.windward.port=28970
-Dframework.windward.advertiseHost=100.64.1.2
```

指定地址须是可互通的私网、回环、链路本地或 100.64/10 网络 IPv4 地址。回环地址只支持同机验证。同一个 MQCHAT 身份同时只允许一个游戏实例占用桥接会话。

## 结构

- `PlanetSocial`：好友授权、开放状态、申请和批准，使用原有加密聊天通道传递非保留的 PLANET 消息，不写入普通聊天记录。
- `PlanetLink`：两个应用间的回环 TCP 桥接，使用私有文件中的随机密钥认证，游戏定时续租。
- `PlanetHost` / `PlanetClient` / `PlanetWire`：房主运行访客物理模拟；访客上传输入，房主返回权威状态。凭证绑定双方身份，60 秒有效、仅可使用一次。挑战握手验证凭证，游戏数据用 AES-GCM 加密。
- `PlanetPlay`：在游戏线程处理世界切换、批准、返回和人物插值；网络线程不直接修改世界或调用 OpenGL。
- `PlanetSave`：按身份隔离种子、个人位置、时间及任务、解谜进度。进入好友星球前保存，访客状态不能写入个人存档。

星球编号和种子从 MQCHAT UUID 确定性生成，外围地形受种子影响；现有手工设计的山谷、村庄和果园保留。不同身份有独立星球及进度，但并非每个地标都完全随机。账号沿用 MQCHAT 身份，没有新增系统登录服务。

## 存档与验证

默认存档：`~/.windward/planets/<MQCHAT UUID>/world.properties`；最近使用的身份：`~/.windward/local-account.properties`。`framework.windward.dataDir` 可修改根目录。游戏与 MQCHAT 应使用相同的 `framework.mqchat.dataDir` 配置。

原有聊天备份不包含星球存档，迁移时需另行复制 `.windward` 目录。没有 MQCHAT 时可单机游玩，首次使用生成本地身份；首次绑定 MQCHAT 后切换到该聊天身份的独立星球。

```bash
bash packages/apps/build.sh mqchat windward
bash packages/apps/windward/tests/run-network-tests.sh
bash packages/apps/windward/tests/run-network-tests.sh --graphics
bash packages/apps/windward/tests/run-tests.sh
```

联网测试需安装 `mosquitto`；图形模式另需 `xvfb-run` 和 OpenGL。测试使用隔离的本机 Broker 和临时账号，不联系实际好友或公共服务。覆盖好友批准、桥接认证、凭证防重放和过期、加密传输、权威移动、好友撤销、访客只读、自动进入、返回存档和断线恢复。图形模式输出 `out/windward-tests/planet-visit.png`。
