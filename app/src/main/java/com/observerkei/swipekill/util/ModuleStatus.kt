package com.observerkei.swipekill.util

/**
 * LSPosed activation flag.
 * Default is false. When the module is actually injected into this process
 * (scope includes com.observerkei.swipekill), HookEntry hooks this method to return true.
 */
object ModuleStatus {

    /**
     * Must stay a pure method with a constant false body so the framework can
     * intercept it. Do not cache the result in a field.
     */
    @JvmStatic
    fun isXposedActive(): Boolean {
        return false
    }
}
