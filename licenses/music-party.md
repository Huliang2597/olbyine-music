# 一起听协议与通知来源

Olbyine 的官方多人一起听接入参考用户提供的 Music Party 项目：

- 项目：https://github.com/tabidachinokaze/music-party
- 本地参考：music-party-main，Music Party 0.13.0。
- 官方多人 HTTP 字段、邀请链接、心跳快照和歌曲操作参考其 src/main/multi-api.ts、src/shared/multiplayer.ts 与 docs/OFFICIAL-MULTIPLAYER.md，使用 Kotlin 原生实现。
- MiniNotificationCodec.kt、ListenTogetherNotifications.kt 及对应测试依据 Music Party 的 mini-codec.ts、mini-notifications.ts、match-notice.ts 移植。原模块源自 tabidachinokaze/folium-mod-music-party，版本 b01525f，许可证 AGPL-3.0-only。
- 原始模块来源：https://github.com/tabidachinokaze/folium-mod-music-party/tree/b01525f。
- 校验令牌请求协议参考 @neteasecloudmusicapienhanced/api 4.40.1 的 register_checktoken_v3.js；不包含上游运行时或官方 APK 源码。

本项目采用 GNU AGPL v3；完整许可证见工程根目录 LICENSE。保留以上来源和原模块许可证声明。通知服务的公开产品标识、公开 RSA 服务密钥属于互操作协议数据，未包含账号令牌、用户 Cookie、聊天记录或测试邀请链接。
