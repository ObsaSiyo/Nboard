package com.nboard.ime

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

internal fun UiDevice.openKeyboardTool(label: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val packageName = instrumentation.targetContext.packageName
    requireNotNull(wait(Until.findObject(By.desc("Tools")), 5_000)) { "Missing tools launcher" }.click()
    waitForIdle()
    val panelSelector = By.res(packageName, "inputToolsPanel")
    repeat(6) {
        // Compose does not publish change events when UI Automator is the only accessibility client.
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        val target = findObject(By.text(label).hasAncestor(panelSelector))
        if (target != null) {
            target.click()
            waitForIdle()
            if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
            return
        }
        val panel = requireNotNull(wait(Until.findObject(panelSelector), 3_000)) { "Missing tools grid" }
        requireNotNull(panel.findObject(By.scrollable(true))) { "Tools grid cannot scroll to $label" }
            .scroll(Direction.DOWN, 0.65f)
        waitForIdle()
    }
    dumpWindowHierarchy(java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "tools-grid-failure.xml"))
    error("Missing tool: $label")
}
