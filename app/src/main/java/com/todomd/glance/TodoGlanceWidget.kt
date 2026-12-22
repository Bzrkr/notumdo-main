package com.todomd.glance

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import com.todomd.Fmt
import com.todomd.MainActivity
import com.todomd.R
import com.todomd.Store
import com.todomd.TaskActivity
import com.todomd.TaskListItem
import java.time.LocalDate

val KEY_IS_DONE = booleanPreferencesKey("is_done")
val KEY_COMPLETING_IDS = stringSetPreferencesKey("completing_ids")
val KEY_VERSION = longPreferencesKey("version")
val PARAM_TASK_ID = ActionParameters.Key<String>("id")
val PARAM_TODAY = ActionParameters.Key<Boolean>("today")
val PARAM_IS_DONE = ActionParameters.Key<Boolean>("is_done")

private const val COMPLETE_VISUAL_DELAY_MS = 800L
private val activeCompleteTokens = ConcurrentHashMap<String, Long>()

class TodoGlanceWidget : GlanceAppWidget() {

    companion object {
        private val textPrimaryProvider = androidx.glance.unit.ColorProvider(R.color.text_primary)
        private val textDimProvider = androidx.glance.unit.ColorProvider(R.color.text_secondary)
        private val textDoneProvider = androidx.glance.unit.ColorProvider(R.color.text_done)
        private val textOverdueProvider = androidx.glance.unit.ColorProvider(R.color.status_overdue)
        private val starActiveProvider = androidx.glance.unit.ColorProvider(R.color.status_starred)
        private val starInactiveProvider = androidx.glance.unit.ColorProvider(R.color.star_inactive)

        suspend fun refresh(context: Context, glanceId: GlanceId) {
            updateAppWidgetState(context, glanceId) { prefs ->
                prefs[KEY_VERSION] = (prefs[KEY_VERSION] ?: 0L) + 1L
            }
            TodoGlanceWidget().update(context, glanceId)
        }

        suspend fun refreshAll(context: Context) {
            val ids = GlanceAppWidgetManager(context).getGlanceIds(TodoGlanceWidget::class.java)
            if (ids.isEmpty()) return
            for (glanceId in ids) {
                refresh(context, glanceId)
            }
        }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appContext = context.applicationContext
        val store = Store.get(appContext)
        val initialPrefs = getAppWidgetState(appContext, PreferencesGlanceStateDefinition, id)
        val initialDone = initialPrefs[KEY_IS_DONE] ?: false
        val initialVersion = initialPrefs[KEY_VERSION] ?: 0L
        val initialItems = store.widgetItems(initialDone)

        provideContent {
            val prefs = currentState<androidx.datastore.preferences.core.Preferences>()
            val isDone = prefs[KEY_IS_DONE] ?: false
            val completingIds = prefs[KEY_COMPLETING_IDS] ?: emptySet()
            val version = prefs[KEY_VERSION] ?: 0L

            var items by remember { mutableStateOf(initialItems) }
            var loadedKey by remember { mutableStateOf(initialDone to initialVersion) }
            LaunchedEffect(isDone, version) {
                val key = isDone to version
                if (loadedKey != key) {
                    items = store.widgetItems(isDone)
                    loadedKey = key
                }
            }
            val today = remember(version) { LocalDate.now() }

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(18.dp)
                    .background(Color(0xE6141413L))
                    .padding(8.dp)
            ) {
                Column(modifier = GlanceModifier.fillMaxSize()) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().height(44.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.circle_done),
                            contentDescription = "App Icon",
                            modifier = GlanceModifier
                                .size(24.dp)
                                .clickable(actionStartActivity<MainActivity>())
                        )
                        Spacer(modifier = GlanceModifier.width(8.dp))
                        Text(
                            text = if (isDone) "Завершено" else "Запланировано",
                            style = TextStyle(
                                color = textPrimaryProvider,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = GlanceModifier
                                .defaultWeight()
                                .clickable(actionStartActivity<MainActivity>())
                        )
                        Image(
                            provider = ImageProvider(R.drawable.ic_swap),
                            contentDescription = "Switch",
                            modifier = GlanceModifier
                                .size(36.dp)
                                .padding(6.dp)
                                .clickable(actionRunCallback<SwitchModeAction>())
                        )
                        Image(
                            provider = ImageProvider(R.drawable.ic_refresh),
                            contentDescription = "Refresh",
                            modifier = GlanceModifier
                                .size(36.dp)
                                .padding(6.dp)
                                .clickable(actionRunCallback<RefreshAction>())
                        )
                        Image(
                            provider = ImageProvider(R.drawable.ic_add),
                            contentDescription = "Add",
                            modifier = GlanceModifier
                                .size(36.dp)
                                .padding(6.dp)
                                .clickable(actionStartActivity<TaskActivity>(actionParametersOf(PARAM_TODAY to true)))
                        )
                    }

                    Spacer(modifier = GlanceModifier.height(4.dp))

                    if (items.isEmpty()) {
                        Box(
                            modifier = GlanceModifier.fillMaxSize().defaultWeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isDone) "Нет завершённых задач" else "Все дела завершены",
                                style = TextStyle(
                                    color = textDimProvider,
                                    fontSize = 14.sp
                                )
                            )
                        }
                    } else {
                        LazyColumn(modifier = GlanceModifier.fillMaxSize().defaultWeight()) {
                            items(items, itemId = { it.id.hashCode().toLong() }) { task ->
                                val isPendingToggle = task.id in completingIds
                                val visuallyDone = if (isDone) !isPendingToggle else isPendingToggle
                                val due = task.due
                                val overdue = due != null && due.isBefore(today)
                                val subText = buildString {
                                    if (task.stepsTotal > 0) {
                                        append("${task.stepsDone}/${task.stepsTotal} ")
                                    }
                                    if (due != null) {
                                        append(Fmt.date(due, today))
                                    }
                                    val c = task.completed
                                    if (isDone && c != null) {
                                        if (isNotEmpty()) append(" · ")
                                        append("Выполнено: ").append(Fmt.dateTime(c, today.year))
                                    }
                                }

                                val checkIcon = when {
                                    isPendingToggle && !isDone -> R.drawable.circle_done_active
                                    visuallyDone -> R.drawable.circle_done
                                    else -> R.drawable.ring
                                }

                                Row(
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp, horizontal = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = GlanceModifier
                                            .size(44.dp)
                                            .clickable(
                                                actionRunCallback<ToggleCompleteAction>(
                                                    actionParametersOf(
                                                        PARAM_TASK_ID to task.id,
                                                        PARAM_IS_DONE to isDone
                                                    )
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            provider = ImageProvider(checkIcon),
                                            contentDescription = "Check",
                                            modifier = GlanceModifier.size(22.dp)
                                        )
                                    }
                                    Column(
                                        modifier = GlanceModifier
                                            .defaultWeight()
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                            .clickable(
                                                actionStartActivity<TaskActivity>(
                                                    actionParametersOf(PARAM_TASK_ID to task.id)
                                                )
                                            )
                                    ) {
                                        Text(
                                            text = task.title,
                                            maxLines = 1,
                                            style = TextStyle(
                                                color = if (visuallyDone) textDoneProvider else textPrimaryProvider,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Medium,
                                                textDecoration = if (visuallyDone) TextDecoration.LineThrough else TextDecoration.None
                                            )
                                        )
                                        if (subText.isNotEmpty()) {
                                            Text(
                                                text = subText,
                                                maxLines = 1,
                                                style = TextStyle(
                                                    color = if (overdue) textOverdueProvider else textDimProvider,
                                                    fontSize = 12.sp,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            )
                                        }
                                    }
                                    if (task.hasRepeat) {
                                        Image(
                                            provider = ImageProvider(R.drawable.ic_repeat),
                                            contentDescription = "Repeat",
                                            modifier = GlanceModifier.size(18.dp).padding(2.dp)
                                        )
                                    }
                                    Box(
                                        modifier = GlanceModifier
                                            .size(44.dp)
                                            .clickable(
                                                actionRunCallback<ToggleStarAction>(
                                                    actionParametersOf(PARAM_TASK_ID to task.id)
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            provider = ImageProvider(if (task.starred) R.drawable.ic_star_filled else R.drawable.ic_star),
                                            contentDescription = "Star",
                                            colorFilter = ColorFilter.tint(
                                                if (task.starred) starActiveProvider else starInactiveProvider
                                            ),
                                            modifier = GlanceModifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

class TodoGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodoGlanceWidget()
}

class SwitchModeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { prefs ->
            val cur = prefs[KEY_IS_DONE] ?: false
            prefs[KEY_IS_DONE] = !cur
            prefs[KEY_COMPLETING_IDS] = emptySet()
        }
        TodoGlanceWidget().update(context, glanceId)
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { prefs ->
            prefs[KEY_COMPLETING_IDS] = emptySet()
            prefs[KEY_VERSION] = (prefs[KEY_VERSION] ?: 0L) + 1L
        }
        TodoGlanceWidget().update(context, glanceId)
    }
}

class ToggleCompleteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[PARAM_TASK_ID] ?: return
        val isDone = parameters[PARAM_IS_DONE] ?: false

        var cancelled = false
        updateAppWidgetState(context, glanceId) { prefs ->
            val current = prefs[KEY_COMPLETING_IDS] ?: emptySet()
            if (id in current) {
                cancelled = true
                activeCompleteTokens.remove(id)
                prefs[KEY_COMPLETING_IDS] = current - id
            } else {
                prefs[KEY_COMPLETING_IDS] = current + id
            }
        }
        if (cancelled) {
            TodoGlanceWidget().update(context, glanceId)
            return
        }

        val token = System.nanoTime()
        activeCompleteTokens[id] = token
        TodoGlanceWidget().update(context, glanceId)

        delay(COMPLETE_VISUAL_DELAY_MS)
        if (!activeCompleteTokens.remove(id, token)) return

        var shouldCommit = false
        updateAppWidgetState(context, glanceId) { prefs ->
            val current = prefs[KEY_COMPLETING_IDS] ?: emptySet()
            if (id in current) {
                shouldCommit = true
                prefs[KEY_COMPLETING_IDS] = current - id
            }
        }
        if (shouldCommit) {
            val res = withContext(Dispatchers.IO) {
                val store = Store.get(context)
                if (isDone) store.restore(id) else store.complete(id)
            }
            if (res == null) {
                TodoGlanceWidget().update(context, glanceId)
            }
        }
    }
}

class ToggleStarAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[PARAM_TASK_ID] ?: return
        withContext(Dispatchers.IO) {
            Store.get(context).toggleStar(id)
        }
        TodoGlanceWidget.refresh(context, glanceId)
    }
}
