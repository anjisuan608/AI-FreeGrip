package org.anjisuan608.hihonor.ai_freegrip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.anjisuan608.hihonor.ai_freegrip.R
import org.anjisuan608.hihonor.ai_freegrip.log.LogEntry
import org.anjisuan608.hihonor.ai_freegrip.log.LogLevel
import org.anjisuan608.hihonor.ai_freegrip.log.LogRepository
import org.anjisuan608.hihonor.ai_freegrip.ui.theme.AIFreegripTheme

/**
 * MD3 `file_download`（导出）。
 *
 * material-icons-core 不含该图标（该库只收录 56 个常用图标），
 * 按 Material 官方路径用 materialIcon/materialPath 自绘，
 * 避免为一个图标引入 material-icons-extended 全集。
 */
private val FileDownloadIcon = materialIcon(name = "Filled.FileDownload") {
    materialPath {
        moveTo(19f, 9f)
        horizontalLineTo(5f)
        verticalLineTo(9f)
        horizontalLineTo(5f)
        // 箭头与竖线
        moveTo(12f, 3f)
        verticalLineTo(15f)
        horizontalLineTo(10f)
        verticalLineTo(3f)
        close()
        // 托盘
        moveTo(5f, 16f)
        verticalLineTo(19f)
        horizontalLineTo(19f)
        verticalLineTo(16f)
        close()
    }
}

/**
 * MD3 `content_copy`（复制）。
 *
 * 同 [FileDownloadIcon]：material-icons-core 不含该图标，按官方路径自绘。
 */
private val ContentCopyIcon = materialIcon(name = "Filled.ContentCopy") {
    materialPath {
        // 后层方框（偏移）
        moveTo(16f, 1f)
        horizontalLineTo(4f)
        verticalLineTo(1f)
        horizontalLineTo(4f)
        close()
        moveTo(17f, 4f)
        verticalLineTo(22f)
        horizontalLineTo(17f)
        close()
        // 前层方框
        moveTo(8f, 5f)
        horizontalLineTo(2f)
        verticalLineTo(19f)
        horizontalLineTo(8f)
        close()
        moveTo(12f, 8f)
        verticalLineTo(21f)
        horizontalLineTo(12f)
        close()
    }
}

/**
 * 日志页：应用内运行日志的查看、筛选与导出。
 *
 * 布局（参考设计稿）：
 * 1. **工具栏**（顶部）：左侧「显示行数」+ 下拉选择（500 / 2k / 5k / 10k，**记忆**）；
 *    右侧 5 个级别按钮（fatal / error / warn / info / debug），显示各级别条数，
 *    **可点击切换显隐**（默认全显，点击隐藏对应级别，再点恢复；**不记忆**筛选状态）。
 * 2. **日志列表**：左侧行号 + 右侧级别标记与正文，等宽字体便于对齐查看。
 * 3. **底部操作**：导出（`.log` 文件）/ 清除（清空当前日志）。
 *
 * 数据源 [LogRepository]：内存环形缓冲，重启即消失。
 */
@Composable
fun LogScreen(
    repository: LogRepository,
    onExport: (String) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 筛选后的可见条目：每次组合直接读取（SnapshotStateList 的读取即建立观察关系，
    // 新增/删除行时 Compose 只重组受影响的部分），不缓存以免漏掉更新
    val visible = repository.visibleEntries()
    val listState = rememberLazyListState()
    var menuExpanded by remember { mutableStateOf(false) }

    // 有新日志时滚到底部（跟随最新）
    LaunchedEffect(visible.size) {
        if (visible.isNotEmpty()) listState.animateScrollToItem(visible.size - 1)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // ---------------- 工具栏 ----------------
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 行数下拉
            Text(
                text = stringResource(R.string.log_lines_label),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Row(
                        modifier = Modifier
                            .clickable { menuExpanded = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = repository.maxLines.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                        )
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.width(18.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    LogRepository.ALLOWED_MAX_LINES.forEach { value ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = value.toString(),
                                    fontFamily = FontFamily.Monospace,
                                    color = if (value == repository.maxLines) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            },
                            onClick = {
                                repository.updateMaxLines(value)
                                menuExpanded = false
                            },
                        )
                    }
                }
            }

            // 级别筛选按钮（横向可滚动，窄屏不挤压）
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LogLevel.entries.forEach { level ->
                    LevelFilterChip(
                        level = level,
                        count = repository.counts[level] ?: 0,
                        visible = repository.levelVisible[level] != false,
                        onClick = { repository.toggleLevel(level) },
                    )
                }
            }
        }

        HorizontalDivider()

        // ---------------- 日志列表 ----------------
        if (visible.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.log_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(visible, key = { it.seq }) { entry ->
                    // SelectionContainer：长按可选中/复制日志正文中的部分文本
                    SelectionContainer {
                        LogRow(entry = entry)
                    }
                }
            }
        }

        // ---------------- 底部操作 ----------------
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { onExport(repository.exportText()) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = FileDownloadIcon,
                    contentDescription = null,
                    modifier = Modifier.width(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.log_export))
            }
            OutlinedButton(
                onClick = { onCopy(repository.exportText()) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = ContentCopyIcon,
                    contentDescription = null,
                    modifier = Modifier.width(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.log_copy))
            }
            OutlinedButton(
                onClick = { repository.clear() },
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = null,
                    modifier = Modifier.width(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.log_clear))
            }
        }
    }
}

/**
 * 级别筛选按钮：显示「级别名 + 条数」。
 *
 * 隐藏态用低透明度表示（而非移除），保持按钮位置稳定。
 */
@Composable
private fun LevelFilterChip(
    level: LogLevel,
    count: Int,
    visible: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = levelColor(level).copy(alpha = if (visible) 0.22f else 0.06f),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = "$count ${level.name.lowercase()}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = levelColor(level).copy(alpha = if (visible) 1f else 0.4f),
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

/** 单条日志：左侧行号，右侧级别标记 + 正文。 */
@Composable
private fun LogRow(entry: LogEntry) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // 行号（等宽右对齐，便于纵向对齐）
        Text(
            text = entry.seq.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.width(44.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
        // 级别标记
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(14.dp)
                .background(levelColor(entry.level)),
        )
        Spacer(modifier = Modifier.width(8.dp))
        // 正文
        Text(
            text = entry.message,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
            overflow = TextOverflow.Ellipsis,
            maxLines = 3,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 各级别的标识色（与设计稿的色系一致：红/深红/橄榄/蓝灰/深灰）。 */
private fun levelColor(level: LogLevel): Color = when (level) {
    LogLevel.FATAL -> Color(0xFFD32F2F)
    LogLevel.ERROR -> Color(0xFFB71C1C)
    LogLevel.WARN -> Color(0xFF827717)
    LogLevel.INFO -> Color(0xFF455A64)
    LogLevel.DEBUG -> Color(0xFF546E7A)
}

@Preview(showBackground = true, name = "日志页")
@Composable
private fun LogScreenPreview() {
    AIFreegripTheme {
        LogScreen(
            repository = LogRepository.get(androidx.compose.ui.platform.LocalContext.current),
            onExport = {},
            onCopy = {},
        )
    }
}
