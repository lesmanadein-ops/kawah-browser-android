package com.kawah.browser

object RustCore {
    init {
        System.loadLibrary("kawah_core")
    }

    external fun shouldBlockUrl(url: String): Boolean
    external fun setAdblockEnabled(enabled: Boolean)
    external fun getBlockedCount(): Long
    external fun createTab(url: String, isEmber: Boolean, emberMinutes: Int, nowMs: Long): String
    external fun updateTab(tabId: Long, title: String, url: String, nowMs: Long)
    external fun getStateJson(): String
    external fun sleepBackgroundTabs(keepTabId: Long): String
    external fun collectExpiredEmberTabs(nowMs: Long): String
    external fun shouldAutoSleep(usedRamMb: Int): Boolean
    external fun setMemoryLimitMb(limitMb: Int)
    external fun normalizeInputUrl(input: String): String
}
