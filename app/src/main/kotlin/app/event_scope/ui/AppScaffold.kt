package app.event_scope.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.event_scope.R
import app.event_scope.capture.CaptureEvent
import app.event_scope.capture.CaptureToast
import app.event_scope.capture.CaptureViewModel
import app.event_scope.notify.entry
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops
import app.event_scope.dashboard.DrillViewModel
import app.event_scope.ui.theme.ThemeMode
import kotlinx.coroutines.delay

private enum class Tab(val route: String, val label: Int, val icon: ImageVector) {
    DASHBOARD("dashboard", R.string.tab_dashboard, Icons.Default.Home),
    EVENTS("events", R.string.tab_events, Icons.Default.Menu),
    DEFINITIONS("definitions", R.string.tab_definitions, Icons.Default.Build),
}

private const val SETTINGS = "settings"
const val INTEGRATIONS = "integrations"
private const val INBOX = "inbox"
private const val INGEST_LOG = "ingest_log"
private const val FORM_NEW = "form/new/{definitionId}"
private const val FORM_EDIT = "form/edit/{recordId}"
private const val DEF_NEW = "definition/new"
private const val DEF_EDIT = "definition/{definitionId}"
private const val WIDGET_NEW = "widget/new?dashboardId={dashboardId}"
private const val WIDGET_EDIT = "widget/{widgetId}"
private const val GOAL_NEW = "goal/new?dashboardId={dashboardId}"
private const val GOAL_EDIT = "goal/{goalId}"
private const val RECORD = "record/{recordId}"
private const val FORM_DUPLICATE = "form/duplicate/{duplicateId}"
private const val DRILL = "drill/{widgetId}?keys={keys}"

/** Asks for the notification permission the first time a timer or reminder is created (Android 13+), never at install. */
val LocalRequestNotifications = compositionLocalOf { {} }

/** Three tabs plus a Record button in the middle of the bar; Settings sits behind the top bar. */
@Composable
fun AppScaffold(themeMode: ThemeMode, onThemeMode: (ThemeMode) -> Unit, openForm: String? = null, onFormOpened: () -> Unit = {}) {
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val onTab = Tab.entries.any { it.route == route }
    val capture: CaptureViewModel = hiltViewModel()
    val context = LocalContext.current
    val types by capture.types.collectAsState()

    var dashboardName by remember { mutableStateOf<String?>(null) }
    var sheet by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<CaptureToast?>(null) }
    var ask by remember { mutableStateOf<CaptureEvent.AskSecond?>(null) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val requestNotifications = remember {
        {
            val settings = context.entry().captureSettings()
            if (Build.VERSION.SDK_INT >= 33 && !settings.askedNotificationPermission &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                settings.askedNotificationPermission = true
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(openForm) { openForm?.let { nav.navigate("form/new/$it"); onFormOpened() } }
    LaunchedEffect(Unit) {
        capture.events.collect { e ->
            when (e) {
                is CaptureEvent.Toast -> toast = e.toast
                is CaptureEvent.AskSecond -> ask = e
                is CaptureEvent.OpenForm -> nav.navigate("form/new/${e.definitionId}")
                CaptureEvent.TimerStarted -> requestNotifications()
            }
        }
    }
    LaunchedEffect(toast) { if (toast != null) { delay(5_000); toast = null } } // Undo stays for 5 s

    CompositionLocalProvider(LocalRequestNotifications provides requestNotifications) {
        Scaffold(
            containerColor = Ops.colors.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                OpsTopBar(
                    route = route, dashboardName = dashboardName, onTab = onTab, onBack = { nav.popBackStack() },
                    onSettings = { nav.navigate(SETTINGS) },
                )
            },
            bottomBar = {
                if (onTab) OpsBottomBar(
                    selected = route,
                    onTab = { nav.navigate(it.route) { popUpTo(Tab.DASHBOARD.route); launchSingleTop = true } },
                    onRecord = { sheet = true },
                )
            },
        ) { padding ->
            // The one place that keeps content clear of the system bars, cutout and keyboard. The bottom bar already covers part of it on tabs.
            Box(
                Modifier.padding(padding).consumeWindowInsets(padding)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).fillMaxSize(),
            ) {
                NavHost(nav, startDestination = Tab.DASHBOARD.route) {
                    composable(Tab.DASHBOARD.route) {
                        DashboardScreen(
                            DashboardActions(
                                onOpenSettings = { nav.navigate(SETTINGS) }, onAddWidget = { dashboardId -> nav.navigate("widget/new?dashboardId=$dashboardId") },
                                onEditWidget = { nav.navigate("widget/$it") }, onAddGoal = { dashboardId -> nav.navigate("goal/new?dashboardId=$dashboardId") }, onEditGoal = { nav.navigate("goal/$it") }, onOpenInbox = { nav.navigate(INBOX) }, onTitle = { dashboardName = it },
                                onDrill = { id, keys -> nav.navigate("drill/$id?keys=" + android.net.Uri.encode(keys.joinToString(DrillViewModel.SEP))) },
                            ),
                        )
                    }
                    composable(Tab.EVENTS.route) { EventsScreen(onOpen = { nav.navigate("record/$it") }, onDeleteMany = capture::deleteMany) }
                    composable(Tab.DEFINITIONS.route) { DefinitionsScreen(onNew = { nav.navigate(DEF_NEW) }, onEdit = { nav.navigate("definition/$it") }) }
                    composable(SETTINGS) { SettingsScreen(themeMode, onThemeMode, onIntegrations = { nav.navigate(INTEGRATIONS) }) }
                    composable(FORM_NEW, listOf(navArgument("definitionId") { type = NavType.StringType })) {
                        EventFormScreen(onDone = { started -> if (started) requestNotifications(); nav.popBackStack() })
                    }
                    composable(FORM_EDIT, listOf(navArgument("recordId") { type = NavType.StringType })) {
                        EventFormScreen(onDone = { nav.popBackStack() })
                    }
                    composable(INTEGRATIONS) { IntegrationsScreen(onInbox = { nav.navigate(INBOX) }, onLog = { nav.navigate(INGEST_LOG) }) }
                    composable(INGEST_LOG) { IngestLogScreen() }
                    composable(INBOX) { InboxScreen(onOpen = { nav.navigate("record/$it") }, onEdit = { nav.navigate("form/edit/$it") }) }
                    composable(RECORD, listOf(navArgument("recordId") { type = NavType.StringType })) {
                        RecordDetailScreen(
                            onEdit = { nav.navigate("form/edit/$it") }, onDuplicate = { nav.navigate("form/duplicate/$it") },
                            onDelete = { id, name -> capture.delete(id, name); nav.popBackStack() },
                        )
                    }
                    composable(FORM_DUPLICATE, listOf(navArgument("duplicateId") { type = NavType.StringType })) {
                        EventFormScreen(onDone = { started -> if (started) requestNotifications(); nav.popBackStack() })
                    }
                    composable(WIDGET_NEW, listOf(navArgument("dashboardId") { type = NavType.StringType; nullable = true; defaultValue = null })) { WidgetEditorScreen(onDone = { nav.popBackStack() }) }
                    composable(WIDGET_EDIT, listOf(navArgument("widgetId") { type = NavType.StringType })) { WidgetEditorScreen(onDone = { nav.popBackStack() }) }
                    composable(GOAL_NEW, listOf(navArgument("dashboardId") { type = NavType.StringType; nullable = true; defaultValue = null })) { GoalEditorScreen(onDone = { nav.popBackStack() }) }
                    composable(GOAL_EDIT, listOf(navArgument("goalId") { type = NavType.StringType })) { GoalEditorScreen(onDone = { nav.popBackStack() }) }
                    composable(DRILL, listOf(navArgument("widgetId") { type = NavType.StringType }, navArgument("keys") { type = NavType.StringType; defaultValue = "" })) {
                        DrillScreen(onOpen = { nav.navigate("record/$it") })
                    }
                    composable(DEF_NEW) { DefinitionEditorScreen(onDone = { nav.popBackStack() }, requestNotifications = requestNotifications) }
                    composable(DEF_EDIT, listOf(navArgument("definitionId") { type = NavType.StringType })) {
                        DefinitionEditorScreen(onDone = { nav.popBackStack() }, requestNotifications = requestNotifications)
                    }
                }
                toast?.let { t ->
                    ToastBar(t, Modifier.align(Alignment.BottomCenter).padding(8.dp),
                        onUndo = { capture.undo(t); toast = null },
                        onEdit = if (t.canEdit) ({ toast = null; nav.navigate("form/edit/${t.recordId}") }) else null)
                }
            }
        }

        if (sheet) RecordSheet(
            types = types,
            onQuickLog = { sheet = false; capture.quickLog(it.meta.id) },
            onOpenForm = { sheet = false; nav.navigate("form/new/${it.meta.id}") },
            onNewType = { sheet = false; nav.navigate(DEF_NEW) },
            onDismiss = { sheet = false },
        )

        ask?.let { a ->
            AlertDialog(
                onDismissRequest = { ask = null },
                title = { Text(stringResource(R.string.ask_running_title, a.definition.name)) },
                text = { Text(stringResource(R.string.ask_running_text)) },
                confirmButton = { TextButton({ a.running.forEach { capture.stop(it.meta.id, a.definition.name) }; ask = null }) { Text(stringResource(R.string.stop)) } },
                dismissButton = {
                    Row {
                        TextButton({ ask = null }) { Text(stringResource(R.string.cancel)) }
                        TextButton({ capture.quickLog(a.definition.meta.id, allowSecond = true); ask = null }) { Text(stringResource(R.string.ask_start_another)) }
                    }
                },
            )
        }
    }
}

@Composable
private fun ToastBar(t: CaptureToast, modifier: Modifier, onUndo: () -> Unit, onEdit: (() -> Unit)?) {
    val c = Ops.colors
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)).background(c.textStrong).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val msg = when (t.kind) {
            CaptureToast.Kind.LOGGED -> R.string.toast_logged
            CaptureToast.Kind.STARTED -> R.string.toast_started
            CaptureToast.Kind.STOPPED -> R.string.toast_stopped
            CaptureToast.Kind.DELETED -> R.string.toast_deleted
            CaptureToast.Kind.DELETED_MANY -> R.string.toast_deleted
        }
        Text(if (t.kind == CaptureToast.Kind.DELETED_MANY) pluralStringResource(R.plurals.toast_deleted_many, t.ids.size, t.ids.size) else stringResource(msg, t.name), color = c.background, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (t.kind != CaptureToast.Kind.STOPPED) TextButton(onUndo) { Text(stringResource(R.string.undo), color = c.green) }
        onEdit?.let { TextButton(it) { Text(stringResource(R.string.edit), color = c.green) } }
    }
}

@Composable
private fun OpsTopBar(route: String?, dashboardName: String?, onTab: Boolean, onBack: () -> Unit, onSettings: () -> Unit) {
    val c = Ops.colors
    Column(Modifier.background(c.panel).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!onTab) {
                BarIcon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), onBack)
            } else {
                Icon(Icons.Default.Home, null, tint = c.muted, modifier = Modifier.padding(start = 10.dp, end = 4.dp).size(18.dp))
            }
            Text(
                if (route == Tab.DASHBOARD.route && !dashboardName.isNullOrBlank()) dashboardName else stringResource(
                    when {
                        route == SETTINGS -> R.string.settings
                        route == INTEGRATIONS -> R.string.integrations_title
                        route == INBOX -> R.string.inbox_title
                        route == INGEST_LOG -> R.string.ingest_log_title
                        route == FORM_NEW -> R.string.title_log_event
                        route == FORM_EDIT -> R.string.title_edit_event
                        route == FORM_DUPLICATE -> R.string.title_duplicate_event
                        route == RECORD -> R.string.title_record
                        route == WIDGET_NEW || route == WIDGET_EDIT -> R.string.title_widget
                        route == GOAL_NEW || route == GOAL_EDIT -> R.string.title_goal
                        route == DRILL -> R.string.title_drill
                        route == DEF_NEW -> R.string.title_new_type
                        route == DEF_EDIT -> R.string.title_edit_type
                        route == Tab.EVENTS.route -> R.string.tab_events
                        route == Tab.DEFINITIONS.route -> R.string.tab_definitions
                        else -> R.string.dashboard_title
                    },
                ),
                color = c.textStrong, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
            )
            if (onTab) BarIcon(Icons.Default.Settings, stringResource(R.string.settings), onSettings)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

@Composable
private fun BarIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = Ops.colors.text, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun OpsBottomBar(selected: String?, onTab: (Tab) -> Unit, onRecord: () -> Unit) {
    val c = Ops.colors
    // not safeDrawing: that includes the keyboard, and the bar should stay behind it
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    Column(Modifier.background(c.panel).windowInsetsPadding(insets)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            NavItem(Tab.DASHBOARD, selected, onTab, Modifier.weight(1f))
            NavItem(Tab.EVENTS, selected, onTab, Modifier.weight(1f))
            Column(
                Modifier.weight(1f).height(64.dp).clickable(role = Role.Button, onClick = onRecord),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.width(44.dp).height(24.dp).clip(RoundedCornerShape(2.dp)).background(c.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, null, tint = c.onAccent, modifier = Modifier.size(20.dp))
                }
                Text(stringResource(R.string.record), color = c.textStrong, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
            }
            NavItem(Tab.DEFINITIONS, selected, onTab, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NavItem(tab: Tab, selected: String?, onTab: (Tab) -> Unit, modifier: Modifier) {
    val c = Ops.colors
    val on = selected == tab.route
    val accent = c.accent
    Column(
        modifier.height(64.dp)
            .drawBehind { if (on) drawRect(accent, size = Size(size.width, 2.dp.toPx())) }
            .clickable(role = Role.Tab) { onTab(tab) },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        // The label carries the meaning; the colour change is backed by the accent bar on top, never colour alone.
        Icon(tab.icon, null, tint = if (on) c.textStrong else c.muted, modifier = Modifier.size(20.dp))
        Text(stringResource(tab.label), color = if (on) c.textStrong else c.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
    }
}
