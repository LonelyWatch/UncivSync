# UncivSync 1.0.04 (LonelyWatch fork)

## 简体中文

- 修复攻下城市后吞并、傀儡、夷平或解放操作未完成，导致后续攻击被服务端拒绝的问题。
- 未完成的占领决定不会被提前关闭弹窗清除，存档重载后仍可处理；重复提交吞并或傀儡不会再次扣人口或获得征服奖励。
- 修复城市归属变化当回合的客户端领土及视野缓存，吞并后立即显示城市。
- 新增 15 项占领处理及 4 项客户端视野回归检查。
- 客户端与服务端统一为 1.0.04；Android versionCode 为 1262，独立包名为 `io.github.lonelywatch.uncivsync`，使用分叉自己的签名。

请同时更新客户端与服务端；本版本由 LonelyWatch 分叉构建，不是上游官方发行版。

## English

- Complete pending city-conquest choices before consuming their alerts, including after a save reload.
- Reject unauthorized or invalid choices and avoid applying conquest rewards/population loss twice on repeated annex/puppet requests.
- Refresh both owners' territory and visibility caches immediately after client-side city transfers.
- Add 15 server conquest checks and 4 client visibility checks, using an unpublished local save fixture.
- Align the client and server at 1.0.04; Android versionCode 1262 uses a separate application ID and fork signing key.

Update both clients and the server. This is an independent LonelyWatch fork build.

---

# UncivSync 1.0.03

## 简体中文

- 修复掉线重连后的回合就绪状态丢失。
- 修复宗教、核弹和空中扫荡的同步问题。
- 完善间谍、编队换位、单位赠送和改名的同步。
- 修复部分操作更新丢失，并加强状态一致性检查。

请同时更新客户端与服务端至 1.0.03。

## English

- Fixed lost turn-readiness state after reconnecting.
- Fixed synchronization of religion, nuclear strikes, and air sweeps.
- Improved synchronization of spies, formation swaps, unit gifts, and renaming.
- Fixed dropped state updates and strengthened consistency checks.

Update both clients and the server to 1.0.03.
