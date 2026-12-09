@file:Suppress("LongMethod")

package com.danielwkh.weime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.awaitFirstDown
import androidx.compose.ui.input.pointer.awaitPointerEvent
import androidx.compose.ui.input.pointer.consume
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 可由 ImeService 持有的面板狀態。組字內容不放在這裡，避免面板重繪清掉輸入狀態。 */
data class MorePanelState(
    val fullCode: Boolean = false,
    val clearBeforeScan: Boolean = true,
    val simplified: Boolean = false,
    val appearance: AppearanceChoice = AppearanceChoice.SYSTEM
)

enum class AppearanceChoice { SYSTEM, LIGHT, DARK }

enum class MoreRoute { ROOT, CLIPBOARD, EMOJI, VOICE }

enum class VoiceState { IDLE, RECORDING, RECOGNIZING, ERROR }

data class ClipboardItem(val id: Long, val text: String)

@Composable
fun WeimeKeyboardSurface(
    state: MorePanelState,
    onStateChange: (MorePanelState) -> Unit,
    clipboard: List<ClipboardItem>,
    onCommitClipboard: (String) -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onCancelVoice: () -> Unit,
    onOpenSettings: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
    voiceState: VoiceState = VoiceState.IDLE,
    composingText: String = ""
) {
    var route by rememberSaveable { mutableStateOf(MoreRoute.ROOT) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        KeyboardToolbar(
            fullCode = state.fullCode,
            moreOpen = moreOpen,
            onScan = onScan,
            onToggleFullCode = {
                onStateChange(state.copy(fullCode = !state.fullCode))
            },
            onMore = {
                moreOpen = !moreOpen
                route = MoreRoute.ROOT
            }
        )

        // 這裡接現有 ImeService 的候選區；面板不應清除 composingText。
        if (composingText.isNotEmpty()) {
            Text(
                text = composingText,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (moreOpen) {
            MorePanel(
                route = route,
                state = state,
                clipboard = clipboard,
                voiceState = voiceState,
                onStateChange = onStateChange,
                onRouteChange = { route = it },
                onClose = { moreOpen = false },
                onCommitClipboard = {
                    onCommitClipboard(it)
                    moreOpen = false
                },
                onStartVoice = onStartVoice,
                onStopVoice = onStopVoice,
                onCancelVoice = {
                    onCancelVoice()
                    moreOpen = false
                },
                onOpenSettings = {
                    moreOpen = false
                    onOpenSettings()
                }
            )
        }

        Spacer(Modifier.weight(1f))
        // 實際專案在此放置現有 XML/View 鍵盤或 Compose 鍵盤區。
    }
}

@Composable
private fun KeyboardToolbar(
    fullCode: Boolean,
    moreOpen: Boolean,
    onScan: () -> Unit,
    onToggleFullCode: () -> Unit,
    onMore: () -> Unit
) {
    Surface(tonalElevation = 2.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(onClick = onScan, modifier = Modifier.height(38.dp)) {
                Text("掃描")
            }
            OutlinedButton(onClick = onToggleFullCode, modifier = Modifier.height(38.dp)) {
                Text(if (fullCode) "全碼" else "後六碼")
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onMore, modifier = Modifier.height(38.dp)) {
                Text(if (moreOpen) "關閉" else "更多 ⋯")
            }
        }
    }
}

@Composable
private fun MorePanel(
    route: MoreRoute,
    state: MorePanelState,
    clipboard: List<ClipboardItem>,
    voiceState: VoiceState,
    onStateChange: (MorePanelState) -> Unit,
    onRouteChange: (MoreRoute) -> Unit,
    onClose: () -> Unit,
    onCommitClipboard: (String) -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onCancelVoice: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.5f),
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        tonalElevation = 4.dp,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("更多功能", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("關閉") }
            }
            Divider()

            when (route) {
                MoreRoute.ROOT -> RootMoreContent(
                    state = state,
                    onStateChange = onStateChange,
                    onRouteChange = onRouteChange,
                    onOpenSettings = onOpenSettings
                )
                MoreRoute.CLIPBOARD -> ClipboardContent(
                    items = clipboard,
                    onBack = { onRouteChange(MoreRoute.ROOT) },
                    onCommit = onCommitClipboard
                )
                MoreRoute.EMOJI -> EmojiContent(
                    onBack = { onRouteChange(MoreRoute.ROOT) },
                    onCommit = onCommitClipboard
                )
                MoreRoute.VOICE -> VoiceContent(
                    state = voiceState,
                    onBack = { onRouteChange(MoreRoute.ROOT) },
                    onStart = onStartVoice,
                    onStop = onStopVoice,
                    onCancel = onCancelVoice
                )
            }
        }
    }
}

@Composable
private fun RootMoreContent(
    state: MorePanelState,
    onStateChange: (MorePanelState) -> Unit,
    onRouteChange: (MoreRoute) -> Unit,
    onOpenSettings: () -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(vertical = 4.dp)) {
        item {
            MoreNavigationItem("剪貼簿", "最近複製的文字") { onRouteChange(MoreRoute.CLIPBOARD) }
            MoreNavigationItem("表情", "插入表情符號") { onRouteChange(MoreRoute.EMOJI) }
            MoreNavigationItem("語音輸入", "開始錄音辨識") { onRouteChange(MoreRoute.VOICE) }
            MoreNavigationItem("設定", "輸入法與手勢設定") { onOpenSettings() }
            Divider(modifier = Modifier.padding(vertical = 4.dp))
            MoreSwitchItem(
                title = "簡／繁輸出",
                summary = if (state.simplified) "簡體" else "繁體",
                checked = state.simplified,
                onCheckedChange = { onStateChange(state.copy(simplified = it)) }
            )
            MoreSwitchItem(
                title = "掃描清除原內容",
                summary = if (state.clearBeforeScan) "on：先清除" else "off：接續輸出",
                checked = state.clearBeforeScan,
                onCheckedChange = { onStateChange(state.copy(clearBeforeScan = it)) }
            )
            AppearanceItem(state.appearance) {
                onStateChange(state.copy(appearance = it))
            }
        }
    }
}

@Composable
private fun MoreNavigationItem(title: String, summary: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(summary, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MoreSwitchItem(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            Text(summary, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AppearanceItem(value: AppearanceChoice, onChange: (AppearanceChoice) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("外觀模式", fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppearanceChoice.values().forEach { choice ->
                val selected = choice == value
                if (selected) {
                    Button(onClick = { onChange(choice) }) { Text(choice.label()) }
                } else {
                    OutlinedButton(onClick = { onChange(choice) }) { Text(choice.label()) }
                }
            }
        }
    }
}

@Composable
private fun ClipboardContent(
    items: List<ClipboardItem>,
    onBack: () -> Unit,
    onCommit: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp)) { Text("‹ 返回") }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("尚無剪貼內容", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn {
                items(items, key = { it.id }) { item ->
                    Text(
                        text = item.text,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCommit(item.text) }
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Divider()
                }
            }
        }
    }
}

@Composable
private fun EmojiContent(onBack: () -> Unit, onCommit: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp)) { Text("‹ 返回") }
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            listOf("😀", "😂", "👍", "❤️", "🎉", "✅").forEach { emoji ->
                Text(
                    text = emoji,
                    modifier = Modifier.size(48.dp).clickable { onCommit(emoji) },
                    fontSize = 24.sp
                )
            }
        }
    }
}

@Composable
private fun VoiceContent(
    state: VoiceState,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            when (state) {
                VoiceState.IDLE -> "點擊開始語音輸入"
                VoiceState.RECORDING -> "錄音中"
                VoiceState.RECOGNIZING -> "辨識中"
                VoiceState.ERROR -> "辨識失敗，請重試"
            }
        )
        Spacer(Modifier.height(12.dp))
        when (state) {
            VoiceState.IDLE, VoiceState.ERROR -> Button(onClick = onStart) { Text("開始錄音") }
            VoiceState.RECORDING -> Button(onClick = onStop) { Text("停止錄音") }
            VoiceState.RECOGNIZING -> Text("請稍候…")
        }
        TextButton(onClick = onCancel) { Text("取消") }
        TextButton(onClick = onBack) { Text("‹ 返回") }
    }
}

private fun AppearanceChoice.label(): String = when (this) {
    AppearanceChoice.SYSTEM -> "跟隨系統"
    AppearanceChoice.LIGHT -> "淺色"
    AppearanceChoice.DARK -> "深色"
}

enum class KeyboardBottomMode { CHINESE, ENGLISH, STROKE }

/** 中文、英文、筆畫鍵盤共用的底部功能列。每個功能鍵均使用固定高度及統一內距。 */
@Composable
fun KeyboardBottomBar(
    mode: KeyboardBottomMode,
    onOpenSymbols: () -> Unit,
    onOpenNumbers: () -> Unit,
    onCycleChineseInput: () -> Unit,
    onSwitchEnglish: () -> Unit,
    onEnter: () -> Unit,
    onSpace: () -> Unit,
    onVoiceStart: () -> Unit,
    onVoiceStop: () -> Unit,
    onStrokeZero: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .padding(horizontal = 3.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        when (mode) {
            KeyboardBottomMode.CHINESE -> {
                BottomModeKey("符號", 1.15f, onOpenSymbols)
                BottomModeKey("拼／速／倉／筆", 1.2f, onCycleChineseInput)
                BottomPunctuationKey("，", 0.85f) { }
                SpaceGestureKey(
                    modifier = Modifier.weight(3f),
                    label = "空格",
                    onSpace = onSpace,
                    onVoiceStart = onVoiceStart,
                    onVoiceStop = onVoiceStop,
                    onStrokeZero = null
                )
                BottomPunctuationKey("。", 0.85f) { }
                BottomModeKey("123", 1.15f, onOpenNumbers)
                BottomActionKey("換行", 1.35f, onEnter)
            }
            KeyboardBottomMode.ENGLISH -> {
                BottomModeKey("123", 1.15f, onOpenNumbers)
                BottomModeKey("表情", 0.9f) { }
                BottomPunctuationKey(",", 0.75f) { }
                BottomPunctuationKey(".", 0.75f) { }
                SpaceGestureKey(
                    modifier = Modifier.weight(3.5f),
                    label = "空格",
                    onSpace = onSpace,
                    onVoiceStart = onVoiceStart,
                    onVoiceStop = onVoiceStop,
                    onStrokeZero = null
                )
                BottomModeKey("英", 1f, onSwitchEnglish)
                BottomActionKey("換行", 1.35f, onEnter)
            }
            KeyboardBottomMode.STROKE -> {
                BottomModeKey("符號", 1.15f, onOpenSymbols)
                BottomModeKey("123", 1f, onOpenNumbers)
                SpaceGestureKey(
                    modifier = Modifier.weight(3.4f),
                    label = "空格",
                    onSpace = onSpace,
                    onVoiceStart = onVoiceStart,
                    onVoiceStop = onVoiceStop,
                    onStrokeZero = onStrokeZero
                )
                BottomModeKey("筆", 1f, onCycleChineseInput)
                BottomActionKey("換行", 1.2f, onEnter)
            }
        }
    }
}

@Composable
private fun RowScope.BottomModeKey(label: String, weight: Float, onClick: () -> Unit) {
    BottomKey(label, Modifier.weight(weight), onClick, emphasized = false)
}

@Composable
private fun RowScope.BottomPunctuationKey(label: String, weight: Float, onClick: () -> Unit) {
    BottomKey(label, Modifier.weight(weight), onClick, emphasized = false, textSize = 20.sp)
}

@Composable
private fun RowScope.BottomActionKey(label: String, weight: Float, onClick: () -> Unit) {
    BottomKey(label, Modifier.weight(weight), onClick, emphasized = true)
}

@Composable
private fun BottomKey(
    label: String,
    modifier: Modifier,
    onClick: () -> Unit,
    emphasized: Boolean,
    textSize: androidx.compose.ui.unit.TextUnit = 15.sp
) {
    Surface(
        modifier = modifier.height(44.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(6.dp),
        color = if (emphasized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (emphasized) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, fontSize = textSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * 空白鍵互動規則：短按空格、長按語音、向上滑只在筆畫模式輸出0。
 * 麥克風是長按狀態提示，不是短按動作；因此主標籤固定顯示「空格」。
 */
@Composable
private fun RowScope.SpaceGestureKey(
    modifier: Modifier,
    label: String,
    onSpace: () -> Unit,
    onVoiceStart: () -> Unit,
    onVoiceStop: () -> Unit,
    onStrokeZero: (() -> Unit)?
) {
    val longPressMs = 450L
    val swipeSlop = 24.dp
    var voiceStarted by remember { mutableStateOf(false) }
    var moved by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.height(44.dp).pointerInput(onStrokeZero) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var dy = 0f
                var released = false
                var longPress: Job? = null
                longPress = launch {
                    delay(longPressMs)
                    if (!moved) {
                        voiceStarted = true
                        onVoiceStart()
                    }
                }
                while (!released) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    dy += change.positionChange().y
                    if (abs(dy) > swipeSlop.toPx()) moved = true
                    if (!change.pressed) {
                        released = true
                        longPress.cancel()
                        if (voiceStarted) {
                            onVoiceStop()
                        } else if (onStrokeZero != null && dy < -swipeSlop.toPx()) {
                            onStrokeZero()
                        } else if (!moved) {
                            onSpace()
                        }
                        voiceStarted = false
                        moved = false
                    }
                    change.consume()
                }
            }
        },
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = "長按語音",
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 7.dp),
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/*
Gradle 依賴示例（若採用 Compose）：

implementation(platform("androidx.compose:compose-bom:<version>"))
implementation("androidx.compose.ui:ui")
implementation("androidx.compose.foundation:foundation")
implementation("androidx.compose.material3:material3")
implementation("androidx.activity:activity-compose")

與現有 InputMethodService 整合時，可以把 ComposeView 放進既有的 FrameLayout；
面板的 onCommitClipboard、onStartVoice、onOpenSettings 等 callback 再連回 ImeService。
*/
