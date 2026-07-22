const state = {
    view: 'download',
    settings: null,
    probe: null,
    tasks: [],
    conversions: [],
    counts: {all: 0, in_progress: 0, completed: 0, failed: 0},
    activeStatus: 'in_progress',
    page: 1,
    pageSize: 20,
    total: 0,
    totalPages: 1,
    eventSources: {},
    taskProgress: {},
    platformsExpanded: false,
    saveInfo: {},
    retrySource: null,
    deleteTargets: [],
    conversionDeleteTarget: null,
    selectedTaskId: null,
    selectedTaskIds: new Set(),
    taskActionIds: new Set(),
    loadingTasks: false,
    startingDownload: false,
    conversionSources: {},
    directoryPicker: {
        target: null,
        path: '',
        selectedPath: ''
    }
};

const platforms = [
    ['YouTube', 'youtube'],
    ['facebook', 'facebook'],
    ['Pinterest', 'pinterest'],
    ['Instagram', 'instagram'],
    ['TikTok', 'tiktok'],
    ['Twitter', 'twitter'],
    ['reddit', 'reddit'],
    ['vimeo', 'vimeo'],
    ['dailymotion', 'dailymotion'],
    ['SOUNDCLOUD', 'soundcloud'],
    ['tumblr', 'tumblr'],
    ['NAVER TV', 'navertv']
];

document.addEventListener('DOMContentLoaded', async () => {
    initSidebarState();
    renderPlatforms();
    bindEvents();
    await loadSettings();
    await loadStatus();
    await loadTasks();
    await loadConversions();
    setInterval(loadTasks, 6000);
    setInterval(loadConversions, 6000);
});

function bindEvents() {
    document.getElementById('toggleSidebar').addEventListener('click', toggleSidebar);
    document.querySelectorAll('[data-view]').forEach(button => {
        button.addEventListener('click', () => switchView(button.dataset.view));
    });
    document.getElementById('openPaste').addEventListener('click', openPaste);
    document.getElementById('refreshTasks').addEventListener('click', () => loadTasks());
    document.getElementById('refreshTasksInline').addEventListener('click', () => loadTasks());
    document.getElementById('openSettings').addEventListener('click', openSettings);
    document.getElementById('togglePlatforms').addEventListener('click', togglePlatforms);
    document.getElementById('chooseDir').addEventListener('click', () => chooseDirectory('global'));
    document.getElementById('chooseDirFromModal').addEventListener('click', () => chooseDirectory('download'));
    document.getElementById('chooseSettingsDir').addEventListener('click', () => chooseDirectory('settings'));
    document.getElementById('settingsDir').addEventListener('click', () => chooseDirectory('settings'));
    document.getElementById('directoryGo').addEventListener('click', () => browseDirectory(document.getElementById('directoryPathInput').value));
    document.getElementById('directoryPathInput').addEventListener('keydown', event => {
        if (event.key === 'Enter') browseDirectory(event.target.value);
    });
    document.getElementById('directoryUp').addEventListener('click', browseParentDirectory);
    document.getElementById('createFolder').addEventListener('click', createFolder);
    document.getElementById('confirmDirectory').addEventListener('click', confirmDirectory);
    document.getElementById('probeBtn').addEventListener('click', probeUrl);
    document.getElementById('startDownload').addEventListener('click', startDownload);
    document.getElementById('urlInput').addEventListener('input', updatePasteMode);
    document.getElementById('saveSettings').addEventListener('click', saveSettings);
    document.getElementById('updateDependencies').addEventListener('click', updateDependencies);
    document.getElementById('searchInput').addEventListener('keydown', event => {
        if (event.key === 'Enter') {
            state.selectedTaskId = null;
            state.page = 1;
            loadTasks();
        }
    });
    document.querySelectorAll('[data-status-tab]').forEach(button => {
        button.addEventListener('click', () => switchStatus(button.dataset.statusTab));
    });
    document.getElementById('pageSizeSelect').addEventListener('change', event => {
        state.pageSize = Number(event.target.value || 20);
        state.page = 1;
        state.selectedTaskId = null;
        loadTasks();
    });
    document.getElementById('prevPage').addEventListener('click', () => goPage(state.page - 1));
    document.getElementById('nextPage').addEventListener('click', () => goPage(state.page + 1));
    document.getElementById('pageJump').addEventListener('keydown', event => {
        if (event.key === 'Enter') {
            goPage(Number(event.target.value || 1));
        }
    });
    document.getElementById('confirmDelete').addEventListener('click', confirmDelete);
    document.getElementById('selectAllTasks').addEventListener('change', toggleSelectAllTasks);
    document.getElementById('bulkDelete').addEventListener('click', openBulkDeleteModal);
    document.getElementById('openConvertAdd').addEventListener('click', pickConvertFiles);
    document.getElementById('emptyPickConvertFiles').addEventListener('click', pickConvertFiles);
    document.getElementById('toggleConvertAdd').addEventListener('click', toggleConvertAddMenu);
    document.getElementById('pickConvertFiles').addEventListener('click', pickConvertFiles);
    document.getElementById('pickConvertFolder').addEventListener('click', pickConvertFolder);
    document.getElementById('startConversions').addEventListener('click', startConversions);
    document.getElementById('convertOutputFormat').addEventListener('change', renderConversions);
    document.getElementById('refreshConversions').addEventListener('click', () => loadConversions());
    document.getElementById('openSettingsFromConvert').addEventListener('click', openSettings);
    document.getElementById('confirmConversionDelete').addEventListener('click', confirmConversionDelete);
    document.querySelectorAll('[data-close]').forEach(button => {
        button.addEventListener('click', () => closeModal(button.dataset.close));
    });
}

function initSidebarState() {
    const collapsed = localStorage.getItem('videodown.sidebarCollapsed') === 'true';
    document.querySelector('.shell').classList.toggle('sidebar-collapsed', collapsed);
    const toggle = document.getElementById('toggleSidebar');
    if (toggle) {
        toggle.title = collapsed ? '展开导航' : '收起导航';
        toggle.setAttribute('aria-label', toggle.title);
    }
}

function toggleSidebar() {
    const shell = document.querySelector('.shell');
    const collapsed = !shell.classList.contains('sidebar-collapsed');
    shell.classList.toggle('sidebar-collapsed', collapsed);
    localStorage.setItem('videodown.sidebarCollapsed', String(collapsed));
    const toggle = document.getElementById('toggleSidebar');
    toggle.title = collapsed ? '展开导航' : '收起导航';
    toggle.setAttribute('aria-label', toggle.title);
}

function switchView(view) {
    if (!['download', 'convert'].includes(view)) return;
    state.view = view;
    document.querySelectorAll('[data-view]').forEach(button => {
        button.classList.toggle('active', button.dataset.view === view);
    });
    document.querySelectorAll('.view-panel').forEach(panel => {
        panel.classList.toggle('hidden', panel.id !== `${view}View`);
    });
    document.querySelectorAll('[data-toolbar-view]').forEach(group => {
        group.classList.toggle('hidden', group.dataset.toolbarView !== view);
    });
    if (view === 'convert') {
        loadConversions();
    } else {
        loadTasks();
    }
}

function renderPlatforms() {
    const grid = document.getElementById('platformGrid');
    grid.classList.toggle('expanded', state.platformsExpanded);
    grid.innerHTML = platforms.map(([name, cls]) => `
        <span class="platform-chip ${cls}">${escapeHtml(name)}</span>
    `).join('');
    const toggle = document.getElementById('togglePlatforms');
    toggle.textContent = state.platformsExpanded ? '收起平台' : `全部 ${platforms.length} 个平台`;
    toggle.setAttribute('aria-expanded', String(state.platformsExpanded));
}

function togglePlatforms() {
    state.platformsExpanded = !state.platformsExpanded;
    renderPlatforms();
}

async function loadStatus() {
    const strip = document.getElementById('systemStatus');
    try {
        const status = await api('/api/system/status');
        const yt = status.ytDlp && status.ytDlp.available ? status.ytDlp.version : 'yt-dlp 不可用';
        const ff = status.ffmpeg && status.ffmpeg.available ? status.ffmpeg.version : 'ffmpeg 不可用';
        const deno = status.deno && status.deno.available ? status.deno.version : 'Deno 不可用';
        const runtime = status.jsRuntime || '-';
        strip.textContent = `Java ${status.javaVersion} | ${yt} | ${ff} | ${deno} | JS runtime: ${runtime}`;
    } catch (error) {
        strip.textContent = `系统检测失败: ${error.message}`;
    }
}

async function loadSettings() {
    state.settings = await api('/api/settings');
    document.getElementById('downloadDirInput').value = state.settings.downloadDir;
    document.getElementById('settingsDir').value = state.settings.downloadDir;
    document.getElementById('settingsResolution').value = state.settings.defaultResolution || 'best';
    renderConcurrencySelect(state.settings);
    document.getElementById('settingsConcurrency').value = String(state.settings.maxConcurrency || state.settings.recommendedConcurrency || 1);
    document.getElementById('settingsDownloadThumbnail').checked = !!state.settings.downloadThumbnail;
    document.getElementById('settingsCookiesBrowser').value = state.settings.cookiesFromBrowser || '';
    document.getElementById('settingsCookiesFile').value = state.settings.cookiesFile || '';
    await Promise.all([loadSaveInfo('global'), loadSaveInfo('download')]);
}

async function saveSettings() {
    const payload = {
        downloadDir: document.getElementById('settingsDir').value,
        defaultResolution: document.getElementById('settingsResolution').value,
        maxConcurrency: Number(document.getElementById('settingsConcurrency').value || 1),
        noPlaylist: state.settings ? !!state.settings.noPlaylist : true,
        downloadThumbnail: document.getElementById('settingsDownloadThumbnail').checked,
        cookiesFromBrowser: document.getElementById('settingsCookiesBrowser').value,
        cookiesFile: document.getElementById('settingsCookiesFile').value
    };
    try {
        state.settings = await api('/api/settings', {
            method: 'PUT',
            body: JSON.stringify(payload)
        });
        document.getElementById('downloadDirInput').value = state.settings.downloadDir;
        await loadSettings();
        document.getElementById('settingsHint').textContent = '设置已保存';
    } catch (error) {
        document.getElementById('settingsHint').textContent = error.message;
    }
}

async function updateDependencies() {
    const button = document.getElementById('updateDependencies');
    const log = document.getElementById('dependencyUpdateLog');
    button.disabled = true;
    button.classList.add('loading');
    button.innerHTML = '<span class="button-spinner"></span>更新中...';
    log.classList.remove('hidden');
    log.textContent = '正在检查并更新 yt-dlp / ffmpeg / Deno，请稍候...\n这可能需要几十秒时间。';
    try {
        const result = await api('/api/system/update-dependencies', {method: 'POST'});
        const lines = [];
        lines.push('━━━ 更新前: ' + (result.beforeStatus || '-') + ' ━━━');
        lines.push('');
        if (result.log) {
            lines.push(result.log);
        } else {
            lines.push('没有输出日志');
        }
        lines.push('━━━ 更新后: ' + (result.afterStatus || '-') + ' ━━━');
        log.textContent = lines.join('\n');
        await loadStatus();
    } catch (error) {
        log.textContent = '更新失败: ' + error.message;
    } finally {
        button.disabled = false;
        button.classList.remove('loading');
        button.textContent = '一键更新依赖';
    }
}

function renderConcurrencySelect(settings) {
    const select = document.getElementById('settingsConcurrency');
    const limit = Math.max(1, Number(settings.maxConcurrencyLimit || 3));
    const recommended = Math.max(1, Math.min(limit, Number(settings.recommendedConcurrency || 1)));
    select.innerHTML = Array.from({length: limit}, (_, index) => {
        const value = index + 1;
        const label = value === recommended ? `${value}（推荐）` : String(value);
        return `<option value="${value}">${label}</option>`;
    }).join('');
    document.getElementById('settingsConcurrencyHint').textContent = `根据当前设备推荐 ${recommended}，上限 ${limit}`;
}

async function loadTasks() {
    if (state.loadingTasks) return;
    state.loadingTasks = true;
    try {
        const query = document.getElementById('searchInput').value.trim();
        const params = new URLSearchParams({
            statusGroup: state.activeStatus,
            page: String(state.page),
            pageSize: String(state.pageSize)
        });
        if (query) params.set('q', query);
        const response = await api(`/api/downloads?${params.toString()}`);
        state.tasks = (response.items || []).map(normalizeTaskProgress);
        state.counts = response.counts || state.counts;
        state.total = response.total || 0;
        state.page = response.page || 1;
        state.pageSize = response.pageSize || state.pageSize;
        state.totalPages = response.totalPages || 1;
        pruneSelectionToCurrentPage();
        renderTasks();
        state.tasks.forEach(task => {
            if (task.status === 'running' && !state.eventSources[task.id]) {
                subscribeTask(task.id);
            }
        });
    } catch (error) {
        console.error(error);
    } finally {
        state.loadingTasks = false;
    }
}

function switchStatus(status) {
    if (state.activeStatus === status) return;
    state.activeStatus = status;
    state.page = 1;
    state.selectedTaskId = null;
    state.selectedTaskIds.clear();
    loadTasks();
}

function goPage(page) {
    const next = Math.max(1, Math.min(state.totalPages || 1, Number(page || 1)));
    if (next === state.page) return;
    state.page = next;
    state.selectedTaskId = null;
    loadTasks();
}

function renderTasks() {
    renderTaskTabs();
    const list = document.getElementById('taskList');
    const title = statusTitle(state.activeStatus);
    document.getElementById('taskCount').textContent = `${title} ${state.total} 条`;
    if (!state.tasks.length) {
        list.innerHTML = `<div class="empty">暂无${title}任务</div>`;
        renderPagination();
        renderSelectionControls();
        renderTaskDetail();
        return;
    }
    list.innerHTML = state.tasks.map(task => taskHtml(task)).join('');
    list.querySelectorAll('[data-task-id]').forEach(article => {
        article.addEventListener('click', () => selectTask(article.dataset.taskId));
    });
    list.querySelectorAll('[data-select-task], .task-actions button').forEach(element => {
        element.addEventListener('click', event => event.stopPropagation());
    });
    list.querySelectorAll('[data-select-task]').forEach(input => {
        input.addEventListener('change', () => toggleTaskSelection(input.dataset.selectTask, input.checked));
    });
    list.querySelectorAll('[data-pause]').forEach(button => {
        button.addEventListener('click', () => pauseTask(button.dataset.pause));
    });
    list.querySelectorAll('[data-resume]').forEach(button => {
        button.addEventListener('click', () => resumeTask(button.dataset.resume));
    });
    list.querySelectorAll('[data-redownload]').forEach(button => {
        const task = state.tasks.find(item => item.id === button.dataset.redownload);
        button.addEventListener('click', () => openRetryDownload(task));
    });
    list.querySelectorAll('[data-delete]').forEach(button => {
        const task = state.tasks.find(item => item.id === button.dataset.delete);
        button.addEventListener('click', () => openDeleteModal(task));
    });
    list.querySelectorAll('[data-open-location]').forEach(button => {
        const task = state.tasks.find(item => item.id === button.dataset.openLocation);
        button.addEventListener('click', () => openLocation(task));
    });
    list.querySelectorAll('[data-log]').forEach(button => {
        const task = state.tasks.find(item => item.id === button.dataset.log);
        button.addEventListener('click', () => showLog(task));
    });
    renderPagination();
    renderSelectionControls();
    renderTaskDetail();
}

function renderTaskTabs() {
    document.querySelectorAll('[data-status-tab]').forEach(button => {
        const status = button.dataset.statusTab;
        button.classList.toggle('active', status === state.activeStatus);
        const count = state.counts[status] || 0;
        const countNode = button.querySelector('[data-tab-count]');
        if (countNode) countNode.textContent = count;
    });
}

function renderPagination() {
    document.getElementById('pageSizeSelect').value = String(state.pageSize);
    document.getElementById('pageJump').value = String(state.page);
    document.getElementById('pageTotal').textContent = `/ ${state.totalPages}`;
    document.getElementById('pageSummary').textContent = `共 ${state.total} 条`;
    document.getElementById('prevPage').disabled = state.page <= 1;
    document.getElementById('nextPage').disabled = state.page >= state.totalPages;
}

function taskHtml(task) {
    const percent = Math.max(0, Math.min(100, Number(task.progressPercent || 0)));
    const statusClass = `status-${task.status}`;
    const canPause = task.status === 'running' || task.status === 'queued';
    const canResume = task.status === 'paused';
    const canDelete = true;
    const canRedownload = task.status === 'completed' || task.status === 'failed' || task.status === 'canceled';
    const canOpen = !!(task.outputPath || task.saveDir);
    const fileText = task.fileName ? `${task.fileName} · ${formatBytes(task.fileSizeBytes || 0)}` : '';
    const checked = state.selectedTaskIds.has(task.id) ? 'checked' : '';
    const busy = state.taskActionIds.has(task.id);
    const busyAttrs = busy ? 'disabled aria-busy="true"' : '';
    const disabledSelect = busy ? 'disabled' : '';
    const active = task.id === state.selectedTaskId ? ' active' : '';
    const showProgress = task.status === 'running' || task.status === 'queued' || task.status === 'paused';
    return `
        <article class="task${active}" data-task-id="${escapeAttr(task.id)}">
            ${taskThumbHtml(task)}
            <div class="task-body">
                <div class="task-top">
                    <label class="task-check">
                        <input type="checkbox" data-select-task="${task.id}" ${checked} ${disabledSelect}>
                        <span class="task-title" title="${escapeAttr(task.title || task.url)}">${escapeHtml(task.title || task.url)}</span>
                    </label>
                    <span class="${statusClass}">${statusText(task.status)}</span>
                </div>
                ${showProgress ? `<div class="progress"><div style="width:${percent}%"></div></div>` : ''}
                <div class="task-meta">
                    <span class="badge">${escapeHtml(task.platform || 'Other')}</span>
                    <span>${escapeHtml(formatResolutionDisplay(task.selectedResolution || 'best'))}</span>
                    ${showProgress ? `<span>${percent.toFixed(1)}%</span>` : ''}
                    ${(task.status === 'running') ? `<span>${escapeHtml(task.speed || '-')}</span><span>ETA ${escapeHtml(task.eta || '-')}</span>` : ''}
                    ${fileText ? `<span>${escapeHtml(fileText)}</span>` : ''}
                    <span class="path-text">${escapeHtml(task.outputPath || task.saveDir || '')}</span>
                </div>
                ${task.errorMessage ? `<div class="task-message status-failed">${escapeHtml(task.errorMessage)}</div>` : ''}
                <div class="task-actions">
                    ${busy ? `<button disabled><span class="button-spinner small"></span>处理中</button>` : ''}
                    ${canPause && !busy ? `<button data-pause="${task.id}" ${busyAttrs}>暂停</button>` : ''}
                    ${canResume && !busy ? `<button data-resume="${task.id}" ${busyAttrs}>继续</button>` : ''}
                    ${canRedownload && !busy ? `<button data-redownload="${task.id}" ${busyAttrs}>再次下载</button>` : ''}
                    ${canOpen && !busy ? `<button class="icon-action" data-open-location="${task.id}" title="打开所在文件夹" ${busyAttrs}>📁</button>` : ''}
                    ${canDelete && !busy ? `<button data-delete="${task.id}" ${busyAttrs}>删除</button>` : ''}
                    <button data-log="${task.id}" ${busyAttrs}>日志</button>
                </div>
            </div>
        </article>
    `;
}

function selectTask(id) {
    state.selectedTaskId = state.selectedTaskId === id ? null : id;
    renderTasks();
}

function taskThumbHtml(task) {
    const title = escapeAttr(task.title || task.url || '视频封面');
    const poster = mediaUrl(thumbnailPath(task));
    const fallback = `<div class="task-thumb-fallback">${escapeHtml((task.platform || extensionFromPath(task.outputPath) || 'VID').slice(0, 3).toUpperCase())}</div>`;
    if (poster) {
        return `<div class="task-thumb"><img src="${escapeAttr(poster)}" alt="${title}" onerror="this.replaceWith(this.nextElementSibling)">${fallback}</div>`;
    }
    return `<div class="task-thumb">${fallback}</div>`;
}

function renderTaskDetail() {
    const detail = document.getElementById('taskDetail');
    if (!detail) return;
    const task = state.tasks.find(item => item.id === state.selectedTaskId);
    if (!task) {
        detail.classList.add('hidden');
        detail.innerHTML = '';
        return;
    }
    detail.classList.remove('hidden');
    const source = hostFromUrl(task.url);
    const outputDir = dirname(task.outputPath) || task.saveDir || '未记录';
    const outputFile = task.fileName || basename(task.outputPath) || '未记录';
    const extension = task.fileExtension || extensionFromPath(task.outputPath) || extensionFromTranscode(task.transcodeFormat);
    const updatedAt = task.downloadedAt || task.finishedAt || task.createdAt;
    detail.innerHTML = `
        <section class="preview-card">
            <h2 class="preview-title" title="${escapeAttr(task.title || task.url)}">${escapeHtml(task.title || task.url)}</h2>
            ${previewHtml(task)}
        </section>
        <section class="detail-card">
            <div class="detail-group">
                <h3>任务信息</h3>
                ${detailRow('来源', source)}
                ${task.uploader ? uploaderDetailRow(task) : ''}
                ${detailRow('提取器', task.platform || '未记录')}
                ${detailRow('分辨率', formatResolutionDisplay(task.selectedResolution || 'best'))}
                ${detailRow('格式', extension || '未记录')}
                ${detailRow('时长', task.durationSeconds ? formatDuration(task.durationSeconds) : '未记录')}
                ${detailRow('文件大小', formatBytes(task.fileSizeBytes || 0))}
            </div>
            <div class="detail-group">
                <h3>下载信息</h3>
                ${detailRow('创建时间', formatDateTime(task.createdAt))}
                ${detailRow('更新时间', formatDateTime(updatedAt))}
                ${detailRow('下载耗时', formatElapsed(task.createdAt, updatedAt))}
                ${detailRow('URL', compactUrl(task.url), task.url)}
            </div>
            <div class="detail-group">
                <h3>输出信息</h3>
                ${detailRow('输出目录', outputDir, outputDir, true)}
                ${detailRow('输出文件 #1', outputFile, task.outputPath || outputFile, true)}
            </div>
        </section>
    `;
    bindDetailCopyButtons(detail);
}

function previewHtml(task) {
    const outputPath = task.outputPath || '';
    const media = mediaUrl(outputPath);
    const poster = mediaUrl(thumbnailPath(task));
    const status = `<span class="preview-status">${escapeHtml(statusText(task.status))}</span>`;
    if (media && isVideoPath(outputPath)) {
        const content = poster
            ? `<img src="${escapeAttr(poster)}" alt="视频封面" onerror="this.replaceWith(this.nextElementSibling)"><div class="preview-placeholder">暂无视频封面</div>`
            : '<div class="preview-placeholder">暂无视频封面</div>';
        return `<div class="preview-media">${content}<button class="preview-open-player" data-open-player="${escapeAttr(outputPath)}">系统播放器</button>${status}</div>`;
    }
    if (media && isAudioPath(outputPath)) {
        return `<div class="preview-media"><audio controls preload="metadata" src="${escapeAttr(media)}"></audio>${status}</div>`;
    }
    if (poster) {
        return `<div class="preview-media"><img src="${escapeAttr(poster)}" alt="视频封面" onerror="this.parentElement.innerHTML='<div class=&quot;preview-placeholder&quot;>暂无可预览的视频文件</div>'">${status}</div>`;
    }
    return `<div class="preview-media"><div class="preview-placeholder">暂无可预览的视频文件</div>${status}</div>`;
}

function detailRow(label, value, copyValue, wrap) {
    const text = value == null || value === '' ? '未记录' : String(value);
    const copy = copyValue ? `<button class="detail-copy" data-copy="${escapeAttr(copyValue)}" title="复制">⧉</button>` : '';
    const wrapClass = wrap ? ' wrap' : '';
    return `
        <div class="detail-row">
            <span class="detail-label">${escapeHtml(label)}</span>
            <span class="detail-value${wrapClass}" title="${escapeAttr(text)}">${escapeHtml(text)}</span>
            ${copy}
        </div>
    `;
}

function uploaderDetailRow(task) {
    const name = task.uploader || '未记录';
    const url = task.uploaderUrl || '';
    const value = url
        ? `<a class="detail-link" href="${escapeAttr(url)}" target="_blank" rel="noopener noreferrer" title="${escapeAttr(url)}">${escapeHtml(name)}</a>`
        : escapeHtml(name);
    const copy = url ? `<button class="detail-copy" data-copy="${escapeAttr(url)}" title="复制作者主页">⧉</button>` : '';
    return `
        <div class="detail-row">
            <span class="detail-label">上传者</span>
            <span class="detail-value" title="${escapeAttr(name)}">${value}</span>
            ${copy}
        </div>
    `;
}

function bindDetailCopyButtons(root) {
    root.querySelectorAll('[data-copy]').forEach(button => {
        button.addEventListener('click', async event => {
            event.stopPropagation();
            try {
                await navigator.clipboard.writeText(button.dataset.copy || '');
                button.textContent = '✓';
                setTimeout(() => button.textContent = '⧉', 900);
            } catch (error) {
                button.textContent = '!';
                setTimeout(() => button.textContent = '⧉', 900);
            }
        });
    });
    root.querySelectorAll('[data-open-player]').forEach(button => {
        button.addEventListener('click', event => {
            event.stopPropagation();
            openSystemPlayer(button.dataset.openPlayer);
        });
    });
}

function subscribeTask(id) {
    const source = new EventSource(`/api/downloads/${id}/events`);
    state.eventSources[id] = source;
    source.addEventListener('task', event => {
        const task = normalizeTaskProgress(JSON.parse(event.data));
        const index = state.tasks.findIndex(item => item.id === task.id);
        const belongs = taskBelongsToActiveStatus(task);
        if (index >= 0 && belongs) {
            state.tasks[index] = task;
            renderTasks();
        } else if (index >= 0 && !belongs) {
            loadTasks();
        }
        if (task.status !== 'running') {
            source.close();
            delete state.eventSources[id];
            loadTasks();
        }
    });
    source.onerror = () => {
        source.close();
        delete state.eventSources[id];
    };
}

function taskBelongsToActiveStatus(task) {
    if (state.activeStatus === 'completed') return task.status === 'completed';
    if (state.activeStatus === 'failed') return task.status === 'failed' || task.status === 'canceled';
    return task.status === 'queued' || task.status === 'running' || task.status === 'paused';
}

function normalizeTaskProgress(task) {
    const value = Math.max(0, Math.min(100, Number(task.progressPercent || 0)));
    if (task.status === 'completed') {
        task.progressPercent = 100;
        state.taskProgress[task.id] = 100;
        return task;
    }
    const last = Number(state.taskProgress[task.id] || 0);
    const next = Math.min(99.5, Math.max(last, value));
    task.progressPercent = next;
    state.taskProgress[task.id] = next;
    return task;
}

async function openPaste() {
    state.retrySource = null;
    prepareDownloadModal();
    openModal('pasteModal');
    await loadSaveInfo('download');

    const clip = await readClipboardText();
    const urls = parseUrls(clip);
    if (urls.length) {
        document.getElementById('urlInput').value = urls.join('\n');
        updatePasteMode();
        if (urls.length === 1) {
            await probeUrl();
        }
    } else {
        updatePasteMode();
        document.getElementById('pasteHint').textContent = '没有从剪贴板识别到链接，可以手动粘贴。';
    }
}

function prepareDownloadModal(task) {
    state.probe = null;
    document.getElementById('urlInput').value = task ? task.url : '';
    document.getElementById('urlPill').textContent = task ? compactUrl(task.url || '') : '等待链接';
    document.getElementById('pasteHint').textContent = '';
    document.getElementById('batchHint').classList.add('hidden');
    document.getElementById('probeCard').classList.add('hidden');
    document.getElementById('parseState').classList.add('hidden');
    document.getElementById('urlEntry').classList.remove('hidden');
    document.getElementById('downloadDirInput').value = task && task.saveDir ? task.saveDir : state.settings.downloadDir;
    resetResolutionSelect([task && task.selectedResolution ? task.selectedResolution : 'best']);
    document.getElementById('transcodeSelect').value = task && task.transcodeFormat ? task.transcodeFormat : 'none';
    document.getElementById('gpuAcceleration').checked = !!(task && task.gpuAcceleration);
    document.getElementById('downloadNoPlaylist').checked = task ? !!task.noPlaylist : true;
    document.getElementById('downloadThumbnail').checked = task ? !!task.downloadThumbnail : !!(state.settings && state.settings.downloadThumbnail);
}

async function openRetryDownload(task) {
    if (!task) return;
    state.retrySource = task;
    prepareDownloadModal(task);
    openModal('pasteModal');
    await loadSaveInfo('download');
    const probe = await probeUrl();
    setSelectValue('resolutionSelect', task.selectedResolution || 'best');
    if (probe) {
        document.getElementById('pasteHint').textContent = '已带入原任务参数，可重新选择后再次下载';
    }
}

async function probeUrl() {
    const hint = document.getElementById('pasteHint');
    const urls = getUrls();
    if (urls.length > 1) {
        state.probe = null;
        document.getElementById('probeCard').classList.add('hidden');
        hint.textContent = '多个链接将直接创建下载任务，不逐个预解析。';
        updatePasteMode();
        return null;
    }
    if (!urls.length) {
        hint.textContent = '请先粘贴视频链接';
        return null;
    }
    document.getElementById('parseState').classList.remove('hidden');
    document.getElementById('startDownload').disabled = true;
    hint.textContent = '正在解析链接...';
    try {
        const url = urls[0];
        state.probe = await api('/api/videos/probe', {
            method: 'POST',
            body: JSON.stringify({url})
        });
        renderProbe(state.probe);
        hint.textContent = '解析完成，可以选择下载参数';
        return state.probe;
    } catch (error) {
        hint.textContent = error.message;
        return null;
    } finally {
        document.getElementById('parseState').classList.add('hidden');
        if (!state.startingDownload) {
            document.getElementById('startDownload').disabled = false;
        }
    }
}

function renderProbe(probe) {
    document.getElementById('probeCard').classList.remove('hidden');
    document.getElementById('urlPill').textContent = compactUrl(probe.url || '');
    document.getElementById('probeTitle').textContent = probe.title || '未命名视频';
    document.getElementById('probeMeta').textContent = `${formatDuration(probe.durationSeconds)} · ${probe.uploader || probe.platform || '未知来源'}`;
    const thumb = document.getElementById('probeThumb');
    if (probe.thumbnail) {
        thumb.style.backgroundImage = `url("${probe.thumbnail}")`;
        thumb.textContent = '';
    } else {
        thumb.style.backgroundImage = '';
        thumb.textContent = '预览';
    }
    renderResolutionOptions(probe);
}

function renderResolutionOptions(probe) {
    const select = document.getElementById('resolutionSelect');
    const current = select.value || 'best';
    if (probe.formats && probe.formats.length) {
        const groups = {};
        probe.formats.forEach(format => {
            const extension = (format.extension || 'other').toUpperCase();
            groups[extension] = groups[extension] || [];
            groups[extension].push(format);
        });
        select.innerHTML = `<option value="best">最高画质</option>` + Object.keys(groups).map(group => `
            <optgroup label="${escapeAttr(group)}">
                ${groups[group].map(format => `<option value="${escapeAttr(format.value)}">${escapeHtml(format.label)}</option>`).join('')}
            </optgroup>
        `).join('');
        setSelectValue('resolutionSelect', current);
        return;
    }
    resetResolutionSelect(probe.resolutions || ['best']);
    setSelectValue('resolutionSelect', current);
}

function resetResolutionSelect(resolutions) {
    const select = document.getElementById('resolutionSelect');
    select.innerHTML = resolutions.map(value => {
        const label = value === 'best' ? '最高画质' : formatResolutionDisplay(value);
        return `<option value="${escapeAttr(value)}">${escapeHtml(label)}</option>`;
    }).join('');
}

async function startDownload() {
    const hint = document.getElementById('pasteHint');
    const button = document.getElementById('startDownload');
    if (state.startingDownload) return;
    state.startingDownload = true;
    button.disabled = true;
    button.classList.add('loading');
    button.innerHTML = '<span class="button-spinner"></span>正在创建...';
    try {
        const urls = getUrls();
        if (!urls.length) {
            hint.textContent = '请先粘贴视频链接';
            return;
        }
        const options = downloadOptions();
        const created = [];
        if (urls.length > 1) {
            hint.textContent = `正在创建 ${urls.length} 个下载任务...`;
            for (const url of urls) {
                const result = await api('/api/downloads', {
                    method: 'POST',
                    body: JSON.stringify({...options, url})
                });
                collectCreatedTasks(created, result);
            }
        } else {
            if (!state.probe || state.probe.url !== urls[0]) {
                const probe = await probeUrl();
                if (!probe) return;
            }
            const result = await api('/api/downloads', {
                method: 'POST',
                body: JSON.stringify({
                    ...options,
                    url: urls[0],
                    platform: state.probe && state.probe.platform,
                    title: state.probe && state.probe.title,
                    uploader: state.probe && state.probe.uploader,
                    uploaderUrl: state.probe && state.probe.uploaderUrl,
                    durationSeconds: state.probe && state.probe.durationSeconds
                })
            });
            collectCreatedTasks(created, result);
        }
        created.filter(task => task.status === 'running').forEach(task => subscribeTask(task.id));
        state.activeStatus = 'in_progress';
        state.page = 1;
        closeModal('pasteModal');
        await loadTasks();
    } catch (error) {
        hint.textContent = error.message;
    } finally {
        state.startingDownload = false;
        button.disabled = false;
        button.classList.remove('loading');
        button.textContent = '开始下载';
    }
}

function collectCreatedTasks(target, result) {
    const tasks = Array.isArray(result) ? result : [result];
    tasks.filter(Boolean).forEach(task => target.push(normalizeTaskProgress(task)));
}

function downloadOptions() {
    return {
        resolution: document.getElementById('resolutionSelect').value,
        saveDir: document.getElementById('downloadDirInput').value,
        subtitleLanguage: 'none',
        transcodeFormat: document.getElementById('transcodeSelect').value,
        gpuAcceleration: document.getElementById('gpuAcceleration').checked,
        downloadThumbnail: document.getElementById('downloadThumbnail').checked,
        noPlaylist: document.getElementById('downloadNoPlaylist').checked
    };
}

async function pauseTask(id) {
    if (state.taskActionIds.has(id)) return;
    state.taskActionIds.add(id);
    renderTasks();
    try {
        await api(`/api/downloads/${id}/cancel`, {method: 'POST'});
    } finally {
        state.taskActionIds.delete(id);
        await loadTasks();
    }
}

async function resumeTask(id) {
    if (state.taskActionIds.has(id)) return;
    state.taskActionIds.add(id);
    renderTasks();
    try {
        await api(`/api/downloads/${id}/resume`, {method: 'POST'});
    } finally {
        state.taskActionIds.delete(id);
        await loadTasks();
    }
}

async function openLocation(task) {
    if (!task) return;
    const folder = task.outputPath ? dirname(task.outputPath) : task.saveDir;
    try {
        await api('/api/files/open-location', {
            method: 'POST',
            body: JSON.stringify({path: folder || task.outputPath || task.saveDir})
        });
    } catch (error) {
        await copyPathToClipboard(folder || task.outputPath || task.saveDir || '');
    }
}

async function openSystemPlayer(path) {
    if (!path) return;
    try {
        await api('/api/files/open-file', {
            method: 'POST',
            body: JSON.stringify({path})
        });
    } catch (error) {
        await copyPathToClipboard(path);
    }
}

function openDeleteModal(task) {
    if (!task) return;
    state.deleteTargets = [task];
    document.getElementById('deleteFileCheck').checked = false;
    document.getElementById('deleteTitle').textContent = task.title || task.fileName || task.url;
    document.getElementById('deletePath').textContent = (task.status === 'running' || task.status === 'paused')
        ? '运行中或暂停的任务会先取消，并自动清理已下载的临时文件。'
        : (task.outputPath || '');
    openModal('deleteModal');
}

async function confirmDelete() {
    const targets = state.deleteTargets || [];
    if (!targets.length) return;
    const deleteFile = document.getElementById('deleteFileCheck').checked;
    const hint = document.getElementById('deleteHint');
    const button = document.getElementById('confirmDelete');
    hint.textContent = '';
    button.disabled = true;
    button.classList.add('loading');
    button.innerHTML = '<span class="button-spinner"></span>删除中...';
    targets.forEach(task => state.taskActionIds.add(task.id));
    renderTasks();
    const errors = [];
    try {
        for (const task of targets) {
            try {
            await api(`/api/downloads/${encodeURIComponent(task.id)}?deleteFile=${deleteFile}`, {method: 'DELETE'});
            state.selectedTaskIds.delete(task.id);
            } catch (error) {
                errors.push(`${task.title || task.url || task.id}: ${error.message}`);
            }
            state.taskActionIds.delete(task.id);
        }
        await loadTasks();
        if (errors.length) {
            hint.textContent = `已处理 ${targets.length - errors.length} 个，失败 ${errors.length} 个：${errors.slice(0, 3).join('；')}`;
        } else {
            closeModal('deleteModal');
            state.deleteTargets = [];
        }
    } finally {
        targets.forEach(task => state.taskActionIds.delete(task.id));
        button.disabled = false;
        button.classList.remove('loading');
        button.textContent = '删除';
    }
}

function showLog(task) {
    document.getElementById('logBox').textContent = task && task.log ? task.log : '没有日志';
    openModal('logModal');
}

function openSettings() {
    document.getElementById('settingsHint').textContent = '';
    openModal('settingsModal');
}

async function chooseDirectory(target) {
    const startPath = getSavePath(target);
    state.directoryPicker.target = target;
    openModal('directoryModal');
    await renderQuickPaths();
    await browseDirectory(startPath);
}

async function renderQuickPaths() {
    const box = document.getElementById('quickPaths');
    const paths = [
        ['当前保存', getSavePath(state.directoryPicker.target)],
        ['下载目录', state.settings && state.settings.downloadDir],
        ['磁盘根目录', '']
    ].filter(item => item[1] != null);
    box.innerHTML = paths.map(([label, path]) => `
        <button class="quick-path" data-quick-path="${escapeAttr(path)}">
            <span>${escapeHtml(label)}</span>
            <small>${escapeHtml(path || '此电脑')}</small>
        </button>
    `).join('');
    box.querySelectorAll('[data-quick-path]').forEach(button => {
        button.addEventListener('click', () => browseDirectory(button.dataset.quickPath));
    });
}

async function browseDirectory(path) {
    const hint = document.getElementById('directoryHint');
    hint.textContent = '';
    try {
        const url = path ? `/api/files/browse?path=${encodeURIComponent(path)}` : '/api/files/browse';
        const entries = await api(url);
        state.directoryPicker.path = path || '';
        state.directoryPicker.selectedPath = path || '';
        document.getElementById('directoryPathInput').value = path || '';
        renderDirectoryEntries(entries || []);
    } catch (error) {
        hint.textContent = error.message;
    }
}

function renderDirectoryEntries(entries) {
    const list = document.getElementById('directoryList');
    if (!entries.length) {
        list.innerHTML = '<div class="subdir-empty">没有可选文件夹</div>';
        return;
    }
    list.innerHTML = entries.map(entry => `
        <button class="file-row directory-row" data-dir-path="${escapeAttr(entry.path)}">
            <span class="folder-mark"></span>
            <span>${escapeHtml(entry.name || entry.path)}</span>
        </button>
    `).join('');
    list.querySelectorAll('[data-dir-path]').forEach(button => {
        button.addEventListener('click', () => browseDirectory(button.dataset.dirPath));
    });
}

function browseParentDirectory() {
    const path = state.directoryPicker.path || document.getElementById('directoryPathInput').value;
    if (!path) return;
    const clean = path.replace(/[\\/]+$/, '');
    const index = Math.max(clean.lastIndexOf('\\'), clean.lastIndexOf('/'));
    if (index <= 0) {
        browseDirectory('');
        return;
    }
    browseDirectory(clean.slice(0, index));
}

async function createFolder() {
    const nameInput = document.getElementById('newFolderName');
    const name = nameInput.value.trim();
    const hint = document.getElementById('directoryHint');
    if (!name) {
        hint.textContent = '请输入文件夹名称';
        return;
    }
    try {
        const info = await api('/api/files/directory', {
            method: 'POST',
            body: JSON.stringify({parentPath: state.directoryPicker.path, name})
        });
        nameInput.value = '';
        await browseDirectory(info.path);
    } catch (error) {
        hint.textContent = error.message;
    }
}

async function confirmDirectory() {
    const target = state.directoryPicker.target;
    const path = document.getElementById('directoryPathInput').value.trim() || state.directoryPicker.path;
    if (!target || !path) return;
    try {
        const info = await api(`/api/files/info?path=${encodeURIComponent(path)}`);
        await setSavePath(target, info.path, target === 'global');
        closeModal('directoryModal');
    } catch (error) {
        document.getElementById('directoryHint').textContent = error.message;
    }
}

async function loadSaveInfo(target) {
    const path = getSavePath(target);
    if (!path) return;
    try {
        const info = await api(`/api/files/info?path=${encodeURIComponent(path)}`);
        state.saveInfo[target] = info;
        renderSavePicker(target, info);
    } catch (error) {
        renderSavePickerError(target, error.message);
    }
}

function renderSavePicker(target, info) {
    const dom = saveDom(target);
    const name = displayDirName(info.path, info.name);
    const space = `可用 ${formatBytes(info.usableSpaceBytes || 0)}`;
    document.getElementById(dom.name).textContent = name;
    document.getElementById(dom.space).textContent = space;
}

function renderSavePickerError(target, message) {
    const dom = saveDom(target);
    document.getElementById(dom.space).textContent = message;
}

async function setSavePath(target, path, persist) {
    if (target === 'settings') {
        document.getElementById('settingsDir').value = path;
        return;
    }
    if (target === 'global') {
        state.settings.downloadDir = path;
        document.getElementById('downloadDirInput').value = path;
        document.getElementById('settingsDir').value = path;
        if (persist) {
            await api('/api/settings', {
                method: 'PUT',
                body: JSON.stringify(state.settings)
            });
        }
        await Promise.all([loadSaveInfo('global'), loadSaveInfo('download')]);
    } else if (target === 'download') {
        document.getElementById('downloadDirInput').value = path;
        await loadSaveInfo('download');
    }
}

function getSavePath(target) {
    if (target === 'download') {
        return document.getElementById('downloadDirInput').value || (state.settings && state.settings.downloadDir);
    }
    if (target === 'settings') {
        return document.getElementById('settingsDir').value || (state.settings && state.settings.downloadDir);
    }
    return state.settings && state.settings.downloadDir;
}

function saveDom(target) {
    if (target === 'download') {
        return {
            name: 'downloadSaveName',
            space: 'downloadSaveSpace'
        };
    }
    return {
        name: 'saveButtonName',
        space: 'saveButtonSpace'
    };
}

function showTransientHint(target, message) {
    if (target === 'settings') {
        document.getElementById('settingsHint').textContent = message;
    } else if (target === 'download') {
        document.getElementById('pasteHint').textContent = message;
    }
}

function toggleTaskSelection(id, checked) {
    if (checked) {
        state.selectedTaskIds.add(id);
    } else {
        state.selectedTaskIds.delete(id);
    }
    renderSelectionControls();
}

function toggleSelectAllTasks(event) {
    const checked = event.target.checked;
    deletableTasks().forEach(task => {
        if (checked) {
            state.selectedTaskIds.add(task.id);
        } else {
            state.selectedTaskIds.delete(task.id);
        }
    });
    renderTasks();
}

function renderSelectionControls() {
    const deletable = deletableTasks();
    const selected = deletable.filter(task => state.selectedTaskIds.has(task.id));
    const selectAll = document.getElementById('selectAllTasks');
    selectAll.checked = deletable.length > 0 && selected.length === deletable.length;
    selectAll.indeterminate = selected.length > 0 && selected.length < deletable.length;
    selectAll.disabled = deletable.length === 0;
    const button = document.getElementById('bulkDelete');
    button.disabled = deletable.length === 0;
}

function deletableTasks() {
    return state.tasks;
}

function selectedOrVisibleDeletableTasks() {
    const selected = deletableTasks().filter(task => state.selectedTaskIds.has(task.id));
    return selected.length ? selected : deletableTasks();
}

function openBulkDeleteModal() {
    const targets = selectedOrVisibleDeletableTasks();
    if (!targets.length) return;
    state.deleteTargets = targets;
    document.getElementById('deleteFileCheck').checked = false;
    document.getElementById('deleteTitle').textContent = `将删除 ${targets.length} 个任务`;
    const runningCount = targets.filter(task => task.status === 'running' || task.status === 'queued' || task.status === 'paused').length;
    document.getElementById('deletePath').textContent = targets.length === 1
        ? (targets[0].outputPath || '')
        : (runningCount ? `包含 ${runningCount} 个进行中/排队/暂停任务，删除时会先取消；运行中任务会自动清理临时文件。` : '');
    openModal('deleteModal');
}

function pruneSelectionToCurrentPage() {
    const visibleIds = new Set(state.tasks.map(task => task.id));
    Array.from(state.selectedTaskIds).forEach(id => {
        if (!visibleIds.has(id)) {
            state.selectedTaskIds.delete(id);
        }
    });
}

function toggleConvertAddMenu(event) {
    event.stopPropagation();
    const menu = document.getElementById('convertAddMenu');
    const toggle = document.getElementById('toggleConvertAdd');
    const isOpen = menu.classList.toggle('show');
    toggle.classList.toggle('open', isOpen);
    if (isOpen) {
        const closeHandler = function(e) {
            if (!menu.contains(e.target) && e.target !== toggle) {
                menu.classList.remove('show');
                toggle.classList.remove('open');
                document.removeEventListener('click', closeHandler);
            }
        };
        setTimeout(function() { document.addEventListener('click', closeHandler); }, 0);
    }
}

async function pickConvertFiles() {
    document.getElementById('convertAddMenu').classList.remove('show');
    document.getElementById('toggleConvertAdd').classList.remove('open');
    const files = await api('/api/files/pick-files', {
        method: 'POST',
        body: JSON.stringify({inputFormat: document.getElementById('convertInputFormat').value})
    });
    const paths = (files || []).map(file => file.path).filter(Boolean);
    if (paths.length) {
        await createConversionTasks(paths);
    }
}

async function pickConvertFolder() {
    document.getElementById('convertAddMenu').classList.remove('show');
    document.getElementById('toggleConvertAdd').classList.remove('open');
    const info = await api('/api/files/pick-directory', {
        method: 'POST',
        body: JSON.stringify({path: state.settings && state.settings.downloadDir})
    });
    if (info && info.path) {
        await createConversionTasks([info.path]);
    }
}

async function createConversionTasks(inputPaths) {
    await api('/api/conversions', {
        method: 'POST',
        body: JSON.stringify({
            inputPaths,
            inputFormat: document.getElementById('convertInputFormat').value,
            outputFormat: document.getElementById('convertOutputFormat').value
        })
    });
    await loadConversions();
}

async function startConversions() {
    const outputFormat = document.getElementById('convertOutputFormat').value;
    await api(`/api/conversions/start?outputFormat=${encodeURIComponent(outputFormat)}`, {method: 'POST'});
    await loadConversions();
    state.conversions.forEach(task => {
        if ((task.status === 'running' || task.status === 'queued') && !state.conversionSources[task.id]) {
            subscribeConversion(task.id);
        }
    });
}

async function loadConversions() {
    try {
        const tasks = await api('/api/conversions');
        state.conversions = tasks || [];
        renderConversions();
        state.conversions.forEach(task => {
            if ((task.status === 'running' || task.status === 'queued') && !state.conversionSources[task.id]) {
                subscribeConversion(task.id);
            }
        });
    } catch (error) {
        console.error(error);
    }
}

function renderConversions() {
    const list = document.getElementById('conversionList');
    const empty = document.getElementById('convertEmpty');
    const queued = state.conversions.filter(task => task.status === 'queued').length;
    document.getElementById('conversionStartCount').textContent = queued;
    document.getElementById('startConversions').disabled = queued === 0;
    if (!state.conversions.length) {
        list.innerHTML = '';
        list.dataset.signature = '';
        empty.classList.remove('hidden');
        return;
    }
    empty.classList.add('hidden');
    const signature = conversionListSignature();
    if (list.dataset.signature === signature) {
        return;
    }
    list.dataset.signature = signature;
    list.innerHTML = state.conversions.map(conversionHtml).join('');
    list.querySelectorAll('[data-conversion-open]').forEach(button => {
        const task = state.conversions.find(item => item.id === button.dataset.conversionOpen);
        button.addEventListener('click', () => openConversionLocation(task));
    });
    list.querySelectorAll('[data-conversion-cancel]').forEach(button => {
        button.addEventListener('click', () => cancelConversion(button.dataset.conversionCancel));
    });
    list.querySelectorAll('[data-conversion-start]').forEach(button => {
        button.addEventListener('click', () => startConversion(button.dataset.conversionStart));
    });
    list.querySelectorAll('[data-conversion-delete]').forEach(button => {
        const task = state.conversions.find(item => item.id === button.dataset.conversionDelete);
        button.addEventListener('click', () => openConversionDeleteModal(task));
    });
}

function conversionListSignature() {
    const outputFormat = document.getElementById('convertOutputFormat').value || '';
    return outputFormat + '|' + state.conversions.map(task => [
        task.id,
        task.status,
        task.progressPercent,
        task.thumbnailPath,
        task.outputPath,
        task.outputFormat,
        task.errorMessage
    ].join(':')).join('|');
}

function conversionHtml(task) {
    const percent = Math.max(0, Math.min(100, Number(task.progressPercent || 0)));
    const running = task.status === 'running';
    const queued = task.status === 'queued';
    const completed = task.status === 'completed';
    const canStart = !running && !completed;
    const inputName = basename(task.inputPath);
    const outputFolder = dirname(task.outputPath);
    const outputFormat = currentConversionOutputFormat(task);
    const outputPath = conversionTargetPath(task, outputFormat);
    const resolution = task.resolution || '分辨率未知';
    return `
        <article class="conversion-item status-${escapeAttr(task.status)}">
            ${conversionThumbHtml(task)}
            <div class="conversion-main">
                <h3 title="${escapeAttr(inputName)}">${escapeHtml(inputName)}</h3>
                <div class="conversion-flow">
                    <div class="conversion-side">
                        <strong>输入</strong>
                        <div class="conversion-meta">
                            ${conversionInfoItem('格式', (task.inputFormat || '').toUpperCase() || 'VIDEO')}
                            ${conversionInfoItem('时长', formatDuration(task.durationSeconds))}
                            ${conversionInfoItem('大小', formatBytes(task.inputFileSizeBytes || 0))}
                            ${conversionInfoItem('分辨率', resolution)}
                        </div>
                    </div>
                    <div class="conversion-arrow">↔</div>
                    <div class="conversion-side">
                        <strong>目标</strong>
                        <div class="conversion-meta">
                            ${conversionInfoItem('格式', outputFormat.toUpperCase())}
                            ${conversionInfoItem('时长', formatDuration(task.durationSeconds))}
                            ${conversionInfoItem('分辨率', resolution)}
                        </div>
                    </div>
                </div>
                <span class="conversion-badge">${escapeHtml(conversionStatusText(task.status))}</span>
                ${(running || queued) ? `<div class="progress"><div style="width:${queued ? 0 : percent}%"></div></div>` : ''}
                ${task.errorMessage ? `<div class="task-message status-failed">${escapeHtml(task.errorMessage)}</div>` : ''}
                <div class="conversion-path" title="${escapeAttr(outputPath || outputFolder || '')}">${escapeHtml(outputPath || outputFolder || '')}</div>
            </div>
            <div class="conversion-actions">
                ${(running || queued) ? `<button class="icon-action" data-conversion-cancel="${task.id}" title="取消">×</button>` : ''}
                ${canStart ? `<button class="icon-action primary-action" data-conversion-start="${task.id}" title="转换">▷</button>` : ''}
                ${completed ? `<button class="icon-action" data-conversion-open="${task.id}" title="打开所在文件夹">📁</button>` : ''}
                ${!running ? `<button class="icon-action" data-conversion-delete="${task.id}" title="删除">🗑</button>` : ''}
            </div>
        </article>
    `;
}

async function startConversion(id) {
    const outputFormat = document.getElementById('convertOutputFormat').value;
    await api(`/api/conversions/${encodeURIComponent(id)}/start?outputFormat=${encodeURIComponent(outputFormat)}`, {method: 'POST'});
    await loadConversions();
}

function currentConversionOutputFormat(task) {
    if (task.status === 'queued' || task.status === 'failed' || task.status === 'canceled') {
        return document.getElementById('convertOutputFormat').value || task.outputFormat || 'mp4';
    }
    return task.outputFormat || document.getElementById('convertOutputFormat').value || 'mp4';
}

function conversionTargetPath(task, outputFormat) {
    const path = task.outputPath || '';
    if (!path || !outputFormat || task.status === 'running' || task.status === 'completed') {
        return path;
    }
    const dot = path.lastIndexOf('.');
    return dot >= 0 ? path.slice(0, dot + 1) + outputFormat.toLowerCase() : `${path}.${outputFormat.toLowerCase()}`;
}

function conversionThumbHtml(task) {
    const thumbnail = mediaUrl(task.thumbnailPath || '');
    const inputMedia = mediaUrl(task.inputPath || '');
    const label = escapeHtml((task.inputFormat || '').toUpperCase() || 'VIDEO');
    const fallback = `<div class="conversion-thumb-fallback"><span>${label}</span></div>`;
    if (thumbnail) {
        return `<div class="conversion-thumb"><img src="${escapeAttr(thumbnail)}" alt="视频封面" loading="lazy" onerror="this.replaceWith(this.nextElementSibling)">${fallback}</div>`;
    }
    if (inputMedia) {
        return `<div class="conversion-thumb"><video muted preload="metadata" src="${escapeAttr(inputMedia)}"></video><span class="conversion-format-chip">${label}</span></div>`;
    }
    return `<div class="conversion-thumb">${fallback}</div>`;
}

function conversionInfoItem(label, value) {
    return `<span class="conversion-info"><small>${escapeHtml(label)}</small>${escapeHtml(value || '-')}</span>`;
}

function subscribeConversion(id) {
    const source = new EventSource(`/api/conversions/${id}/events`);
    state.conversionSources[id] = source;
    source.addEventListener('task', event => {
        const task = JSON.parse(event.data);
        const index = state.conversions.findIndex(item => item.id === task.id);
        if (index >= 0) {
            state.conversions[index] = task;
        } else {
            state.conversions.unshift(task);
        }
        renderConversions();
        if (!['queued', 'running'].includes(task.status)) {
            source.close();
            delete state.conversionSources[id];
            loadConversions();
        }
    });
    source.onerror = () => {
        source.close();
        delete state.conversionSources[id];
    };
}

async function cancelConversion(id) {
    await api(`/api/conversions/${encodeURIComponent(id)}/cancel`, {method: 'POST'});
    await loadConversions();
}

async function openConversionLocation(task) {
    if (!task) return;
    const folder = task.outputPath ? dirname(task.outputPath) : '';
    try {
        await api('/api/files/open-location', {
            method: 'POST',
            body: JSON.stringify({path: folder || task.outputPath})
        });
    } catch (error) {
        await copyPathToClipboard(folder || task.outputPath || '');
    }
}

function openConversionDeleteModal(task) {
    if (!task) return;
    state.conversionDeleteTarget = task;
    document.getElementById('deleteConvertedFileCheck').checked = false;
    document.getElementById('conversionDeleteTitle').textContent = basename(task.inputPath);
    document.getElementById('conversionDeletePath').textContent = task.outputPath || '';
    document.getElementById('conversionDeleteHint').textContent = '';
    openModal('conversionDeleteModal');
}

async function confirmConversionDelete() {
    const task = state.conversionDeleteTarget;
    if (!task) return;
    const deleteFile = document.getElementById('deleteConvertedFileCheck').checked;
    try {
        await api(`/api/conversions/${encodeURIComponent(task.id)}?deleteFile=${deleteFile}`, {method: 'DELETE'});
        closeModal('conversionDeleteModal');
        await loadConversions();
    } catch (error) {
        document.getElementById('conversionDeleteHint').textContent = error.message;
    }
}

function conversionStatusText(status) {
    const map = {
        queued: '待开始',
        running: '转换中',
        completed: '完成',
        failed: '失败',
        canceled: '已取消'
    };
    return map[status] || status;
}

async function copyPathToClipboard(path) {
    if (!path) return;
    try {
        await navigator.clipboard.writeText(path);
    } catch (error) {
        console.warn('复制路径失败', error);
    }
}

async function api(url, options = {}) {
    const response = await fetch(url, {
        headers: {'Content-Type': 'application/json'},
        ...options
    });
    const text = await response.text();
    const data = text ? JSON.parse(text) : null;
    if (!response.ok) {
        throw new Error(data && data.message ? data.message : response.statusText);
    }
    return data;
}

function openModal(id) {
    document.getElementById(id).classList.remove('hidden');
}

function closeModal(id) {
    document.getElementById(id).classList.add('hidden');
    if (id === 'deleteModal') {
        state.deleteTargets = [];
        document.getElementById('deleteHint').textContent = '';
    }
    if (id === 'directoryModal') {
        state.directoryPicker.target = null;
        document.getElementById('directoryHint').textContent = '';
    }
    if (id === 'conversionDeleteModal') {
        state.conversionDeleteTarget = null;
        document.getElementById('conversionDeleteHint').textContent = '';
    }
}

function getUrls() {
    return parseUrls(document.getElementById('urlInput').value);
}

function parseUrls(text) {
    if (!text) return [];
    return text.split(/\s+/)
        .map(value => value.trim())
        .filter(value => /^https?:\/\//i.test(value));
}

async function readClipboardText() {
    try {
        if (!navigator.clipboard || !navigator.clipboard.readText) {
            return '';
        }
        return await navigator.clipboard.readText();
    } catch (error) {
        return '';
    }
}

function updatePasteMode() {
    const urls = getUrls();
    const batchHint = document.getElementById('batchHint');
    const probeCard = document.getElementById('probeCard');
    const probeBtn = document.getElementById('probeBtn');
    document.getElementById('urlPill').textContent = urls.length === 1 ? compactUrl(urls[0]) : '等待链接';
    if (urls.length > 1) {
        state.probe = null;
        probeCard.classList.add('hidden');
        batchHint.textContent = `已识别 ${urls.length} 个链接，将按每行一个任务下载。`;
        batchHint.classList.remove('hidden');
        probeBtn.disabled = true;
    } else {
        batchHint.classList.add('hidden');
        probeBtn.disabled = false;
    }
}

function setSelectValue(id, value) {
    const select = document.getElementById(id);
    if (!value) return;
    const exists = Array.from(select.options).some(option => option.value === value);
    if (!exists) {
        const option = document.createElement('option');
        option.value = value;
        option.textContent = formatResolutionDisplay(value);
        select.prepend(option);
    }
    select.value = value;
}

function mediaUrl(path) {
    return path ? `/api/files/media?path=${encodeURIComponent(path)}` : '';
}

function thumbnailPath(task) {
    return task && task.coverPath ? task.coverPath : '';
}

function isVideoPath(path) {
    return ['mp4', 'webm', 'mkv', 'mov', 'm4v'].includes(extensionFromPath(path));
}

function isAudioPath(path) {
    return ['mp3', 'm4a', 'aac', 'wav', 'flac', 'ogg'].includes(extensionFromPath(path));
}

function extensionFromPath(path) {
    const name = basename(path);
    const index = name.lastIndexOf('.');
    return index >= 0 ? name.slice(index + 1).toLowerCase() : '';
}

function extensionFromTranscode(value) {
    if (!value || value === 'none') return '';
    return value.toLowerCase();
}

function basename(path) {
    if (!path) return '';
    const clean = String(path).replace(/[\\/]+$/, '');
    const index = Math.max(clean.lastIndexOf('\\'), clean.lastIndexOf('/'));
    return index >= 0 ? clean.slice(index + 1) : clean;
}

function dirname(path) {
    if (!path) return '';
    const clean = String(path).replace(/[\\/]+$/, '');
    const index = Math.max(clean.lastIndexOf('\\'), clean.lastIndexOf('/'));
    return index >= 0 ? clean.slice(0, index) : '';
}

function hostFromUrl(url) {
    try {
        return new URL(url).host || '未记录';
    } catch (error) {
        return url || '未记录';
    }
}

function formatDateTime(value) {
    if (!value) return '未记录';
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return String(value);
    return date.toLocaleString('zh-CN', {hour12: false});
}

function statusTitle(status) {
    const map = {
        all: '全部',
        in_progress: '进行中',
        completed: '完成',
        failed: '失败'
    };
    return map[status] || status;
}

function statusText(status) {
    const map = {
        queued: '排队中',
        running: '下载中',
        paused: '已暂停',
        completed: '已完成',
        failed: '失败',
        canceled: '已取消'
    };
    return map[status] || status;
}

function formatResolutionDisplay(value) {
    if (!value) return 'best';
    if (value.startsWith('format:')) {
        const parts = value.split(':');
        if (parts.length >= 3) {
            return `${parts[2]}p ${parts[1].toUpperCase()}`;
        }
    }
    return value;
}

function displayDirName(path, fallback) {
    if (!path) return fallback || '默认目录';
    const clean = path.replace(/[\\/]+$/, '');
    const index = Math.max(clean.lastIndexOf('\\'), clean.lastIndexOf('/'));
    return index >= 0 ? clean.slice(index + 1) : clean;
}

function compactUrl(url) {
    if (!url) return '等待链接';
    return url.length <= 48 ? url : url.slice(0, 24) + '...' + url.slice(-18);
}

function formatDuration(seconds) {
    const value = Number(seconds || 0);
    if (value <= 0) return '时长未知';
    const hours = Math.floor(value / 3600);
    const minutes = Math.floor((value % 3600) / 60);
    const rest = Math.floor(value % 60);
    return `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}:${String(rest).padStart(2, '0')}`;
}

function formatElapsed(start, end) {
    if (!start || !end) return '未记录';
    const startedAt = new Date(start).getTime();
    const endedAt = new Date(end).getTime();
    if (Number.isNaN(startedAt) || Number.isNaN(endedAt) || endedAt < startedAt) {
        return '未记录';
    }
    return formatDuration(Math.max(1, Math.round((endedAt - startedAt) / 1000)));
}

function formatBytes(bytes) {
    const value = Number(bytes || 0);
    if (value <= 0) return '未知大小';
    const units = ['B', 'KB', 'MB', 'GB', 'TB'];
    let size = value;
    let unit = 0;
    while (size >= 1024 && unit < units.length - 1) {
        size = size / 1024;
        unit += 1;
    }
    return `${size.toFixed(unit === 0 ? 0 : 1)} ${units[unit]}`;
}

function escapeHtml(value) {
    return String(value == null ? '' : value)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#39;');
}

function escapeAttr(value) {
    return escapeHtml(value).replace(/`/g, '&#96;');
}
