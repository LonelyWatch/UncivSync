# UncivSync 1.0.07 (LonelyWatch fork)

- 修复同一城市再次被攻下时，占领弹窗被永久“已看过”记录过滤，导致部队进城但城市仍等待归属选择的问题；覆盖“首都设为傀儡 → 原主夺回 → 再次攻占”的情况。
- 占领选择按服务端当前待处理列表同步；去掉已完成的本地待办，同一待办不重复添加，未完成选择可在再次同步时恢复。
- 占领弹窗按实际观看/控制的文明判断己方城市及占领者，修复同步联机的旧当前玩家指针造成的错误操作路由。
- 新增 9 项反复占领回归检查，保留单次文明介绍的防重复行为以及已有旁观、占领和视野修复。
- 双端客户端与配套服务端版本为 1.0.07，Android versionCode 1265，沿用签名及默认服务器。

This fix requires updating the clients. Existing 1.0.06 server conquest handling
already preserves pending choices; the paired 1.0.07 server retains that behavior.
Fix repeated city-conquest decisions being hidden by a permanent seen-alert key,
including recapturing a formerly puppeted original capital. Route popup choices
using the actual viewer, and add nine regressions without a graphics context.

---

# UncivSync 1.0.06 (LonelyWatch fork)

- 旁观连接明确上报身份；服务端根据权威存档兼容识别旧客户端的旁观者。
- 旁观不进入同步操作/就绪名单，不占用回合名额，不成为房主；清理旧旁观遗留的名册和就绪记录。
- 真人全部就绪后推进回合，旁观自动接收后续状态，无须点击下一回合。
- 旁观按钮显示“Spectating”，无法发送回合、暂停或游戏操作；切换观看文明不会改变旁观身份。
- 新增 12 项旁观回归检查，保留先前占领、视野及停服接管功能。
- 默认服务器仍为 `http://49.233.11.60:30127`；双端客户端与服务端版本为 1.0.06，Android versionCode 1264，沿用签名。

Update clients and server together. Spectators follow authoritative turn snapshots,
never enter the acting/ready roster, and cannot submit gameplay or turn commands.
Legacy clients without an explicit spectator flag are classified using the save.
Add 12 regressions for spectator roles, readiness, reconnects and pushed state.

---

# UncivSync 1.0.05 (LonelyWatch fork)

- 默认多人服务器地址改为 `http://49.233.11.60:30127`，端口不变；保留用户手动保存的其他地址。
- 增加服务端停服接管工具 `unciv.fs.local.FsReassignCiv`，支持新玩家接管现有 AI 文明或明确替补真人文明。默认预览，应用时备份存档和归属文件，并清理旧玩家/UUID 绑定。
- 接管保持当前回合及既有城市、单位；需要重启服务端和重新进入对局，不提供局内即时接管按钮。操作方法见 [server/TAKEOVER.md](server/TAKEOVER.md)。
- 新增 8 项停服接管回归检查；保留 1.0.04 的占领及视野修复。
- Windows / Android 客户端与配套服务端版本为 1.0.05；Android versionCode 为 1263，沿用本分叉包名和签名。

English: change the default multiplayer endpoint to `http://49.233.11.60:30127`.
Add an offline administrator tool for assigning an existing AI civilization or
replacing a human controller, with preview, backups and obsolete ownership cleanup.
Restart the server and reopen the game after applying. Add 8 takeover regressions.
This release retains the previous conquest and visibility fixes.

---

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
