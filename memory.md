# memory.md - 踩坑记录与技术备忘

本文件记录开发过程中踩过的坑、技术难点和解决方案。**每次开发或修改代码前，必须先阅读本文件，避免重复犯错。**

---

## 进程管理

### 进程未释放导致队列阻塞（2026-07-22 修复）

**问题**：在并发下载场景下，点击"取消"或"删除"后前端状态更新了，但后台 `yt-dlp` 进程并没有被真正杀死，导致并发槽位未释放，排队中的任务无法调度。

**根因**：
- `stopProcess()` 先调用 `process.destroy()`（Windows 上对某些进程树不够可靠），再等待 1.5 秒后才 `destroyForcibly()`。
- `cancel()` 方法调用 `stopProcess()` 后还执行了 `cleanupRunningArtifacts()` 删除 `.part` 文件，但此时 `runTask` 线程可能还在跑，进程还没完全退出，文件锁导致清理失败。
- `delete()` 仅在 `status == "running"` 时尝试终止进程，没有处理 `processes` map 中存在进程但状态已被改为其他值的情况。

**解决方案**：
- `stopProcess()` 改为直接 `destroyForcibly()`，并从 `processes` map 中 `remove` 后返回 Process 对象，避免多次操作。
- `delete()` 改为检查 `status == "running" || processes.containsKey(id)` 来确保进程一定被杀死。
- `runTask()` 中进程退出后检查 `status == "canceled" || "paused"` 时直接 `return`，让 `finally` 块释放 `activeCount` 并触发 `schedule()`。

### yt-dlp 断点续传参数注意事项

**要点**：
- yt-dlp 默认支持断点续传：当同名 `.part` 文件存在时，会自动从断点处继续下载。
- **禁止使用** `--no-continue` 或 `--force-overwrites` 参数，否则会破坏续传能力。
- 当前命令中使用 `--no-overwrites`，这个参数不会阻止续传（它只防止覆盖已完成的文件，不影响 `.part` 续传）。
- 暂停时**绝对不能删除** `.part` 和 `.ytdl` 文件，这些是续传必需的进度缓存。
- 恢复下载时，只需重新用相同参数启动 yt-dlp，它会自动找到 `.part` 文件并续传。

---

## 状态机

### 任务状态流转（2026-07-22 更新）

```
queued → running → completed
   ↓        ↓
 paused ← (用户暂停)
   ↓
 queued (用户继续)
   
任何状态 → canceled (用户删除)
任何状态 → failed (异常)
```

- `paused` 状态归入"进行中"标签页（`in_progress` status group）。
- 服务重启时，`paused` 状态的任务会被标记为 `canceled`（因为进程上下文已丢失，无法自动恢复续传）。

---

## 数据库

### Schema 迁移注意事项

- 新增任务状态值（如 `paused`）时，不需要修改 `download_tasks` 表的 `status` 列定义（VARCHAR(32) 足够）。
- 但需要同步更新：
  - `AppRepository.appendStatusPredicate()` 中的状态分组过滤条件。
  - `AppRepository.init()` 中的启动迁移逻辑（重启时清理残留状态）。
  - 前端 `statusText()` 和 `taskBelongsToActiveStatus()` 中的状态映射。

---

## 前端

### SSE 订阅与暂停状态

- 前端只为 `running` 状态的任务建立 SSE 订阅。
- 当任务变为 `paused` 时，SSE 自动关闭（因为 `status !== 'running'`）。
- 恢复后任务变为 `queued`，等调度开始变为 `running` 时，`loadTasks()` 轮询会自动重新建立 SSE。
