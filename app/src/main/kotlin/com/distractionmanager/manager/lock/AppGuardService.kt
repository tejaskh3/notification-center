package com.distractionmanager.manager.lock

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.distractionmanager.domain.lock.ReelFeed
import com.distractionmanager.domain.lock.ReelScrollCounter
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDateTime

/**
 * Enforces the app lock and counts reels. Android delivers every foreground window change
 * here, so a locked app is sent to the home screen as soon as it appears, however it was opened.
 */
class AppGuardService : AccessibilityService() {
    private val managerApplication get() = application as DistractionManagerApplication
    private val reelCounter = ReelScrollCounter()
    private var lastBlockAt = Long.MIN_VALUE
    private var lastBlockedPackage: String? = null
    private var lastLockActive: Boolean? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        connection.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val packageName = event.packageName?.toString() ?: return
        if (packageName == this.packageName) return
        val now = LocalDateTime.now()
        val policy = managerApplication.appLockStore.policy.value
        // Backs up the widget's alarm, which Android may delay, whenever the lock starts or ends.
        val lockActive = policy.isLockActive(now.toLocalTime())
        if (lockActive != lastLockActive) {
            lastLockActive = lockActive
            LockWidget.refresh(this)
        }

        if (policy.isBlocked(packageName, now.toLocalTime())) {
            block(packageName, now)
            return
        }
        if (policy.strict && policy.isLockActive(now.toLocalTime()) && isGuardEscapeScreen(packageName, event)) {
            block(packageName, now)
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) countReel(packageName, event)
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        connection.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        connection.value = false
        super.onDestroy()
    }

    private fun block(
        packageName: String,
        now: LocalDateTime,
    ) {
        val elapsed = SystemClock.elapsedRealtime()
        // Content events arrive in bursts. One trip home per burst is enough.
        if (packageName == lastBlockedPackage && elapsed - lastBlockAt < BLOCK_DEBOUNCE_MILLIS) return
        lastBlockedPackage = packageName
        lastBlockAt = elapsed
        performGlobalAction(GLOBAL_ACTION_HOME)
        val unlocksAt =
            managerApplication.appLockStore.policy.value
                .unlocksAt(now)
        startActivity(LockedAppActivity.intent(this, packageName, unlocksAt))
    }

    /**
     * In strict mode, Settings and package-installer screens that name this app are closed
     * during a lock. That covers turning this service off, force stopping and uninstalling.
     */
    private fun isGuardEscapeScreen(
        packageName: String,
        event: AccessibilityEvent,
    ): Boolean {
        if (packageName !in ESCAPE_PACKAGES) return false
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return false
        }
        val root = rootInActiveWindow ?: return false
        val label = getString(R.string.app_name)
        val serviceLabel = getString(R.string.app_guard_service_label)
        return root.findAccessibilityNodeInfosByText(label).isNotEmpty() ||
            root.findAccessibilityNodeInfosByText(serviceLabel).isNotEmpty()
    }

    private fun countReel(
        packageName: String,
        event: AccessibilityEvent,
    ) {
        val feed = ReelFeed.forPackage(packageName) ?: return
        val viewIds = if (feed.viewIdMarkers.isEmpty()) emptyList() else scrolledViewIds(event)
        val counted = reelCounter.onScroll(packageName, viewIds, SystemClock.elapsedRealtime()) ?: return
        managerApplication.reelCountStore.increment(counted)
    }

    /** The scrolled view and a few ancestors, since the pager ID sits on a parent in some versions. */
    private fun scrolledViewIds(event: AccessibilityEvent): List<String> {
        val ids = mutableListOf<String>()
        var node: AccessibilityNodeInfo? = event.source
        var depth = 0
        while (node != null && depth < MAX_ANCESTORS) {
            node.viewIdResourceName?.let(ids::add)
            node = node.parent
            depth++
        }
        return ids
    }

    companion object {
        private const val BLOCK_DEBOUNCE_MILLIS = 1_500L
        private const val MAX_ANCESTORS = 4
        private val ESCAPE_PACKAGES =
            setOf(
                "com.android.settings",
                "com.samsung.android.settings",
                "com.miui.securitycenter",
                "com.coloros.safecenter",
                "com.oplus.safecenter",
                "com.vivo.permissionmanager",
                "com.google.android.packageinstaller",
                "com.android.packageinstaller",
                "com.samsung.android.packageinstaller",
            )
        private val connection = MutableStateFlow(false)
        internal val connected: StateFlow<Boolean> = connection.asStateFlow()
    }
}

/** Android's own record of enabled accessibility services, true even before the service binds. */
internal fun Context.isAppGuardEnabled(): Boolean {
    val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val component = ComponentName(this, AppGuardService::class.java)
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == component }
}
