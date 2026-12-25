package com.arybishal.filespace

/**
 * Single explicit back policy for the whole app (LAYOUT.md):
 * sheet/dialog → selection → folder parent → route → Home tab → exit.
 * One back press moves exactly one step; the app only exits from the
 * Home root after a confirming second press. Pure logic, unit-tested;
 * Compose BackHandlers in App.kt/Browser.kt execute the decision.
 * Predictive-back compatible: handlers register through
 * OnBackPressedDispatcher (activity-compose BackHandler) and the
 * manifest opts into android:enableOnBackInvokedCallback.
 */
enum class BackAction {
    CLOSE_DIALOG,    // a sheet/dialog/menu is open: close only that
    CLEAR_SELECTION, // multi-select active: clear it, stay in folder
    POP_FOLDER,      // inside a folder stack: go to parent folder
    POP_ROUTE,       // a pushed screen (preview/search/category/…): pop it
    GO_HOME_TAB,     // on a non-Home tab root: switch to Home
    EXIT_PROMPT,     // Home root, first press: warn, do not exit
    EXIT,            // Home root, second press within the window: exit
    CONSUME,         // swallow the press (e.g. onboarding showing)
}

data class BackState(
    val dialogOpen: Boolean = false,
    val selectionActive: Boolean = false,
    /** Browser-internal folder stack size; 0 when not in the browser. */
    val folderDepth: Int = 0,
    /** Pushed-route stack size above the tab roots. */
    val routeDepth: Int = 0,
    val isHomeTab: Boolean = true,
    /** True when a first back press at Home root happened moments ago. */
    val exitArmed: Boolean = false,
    val consume: Boolean = false,
)

fun decideBack(state: BackState): BackAction = when {
    state.consume -> BackAction.CONSUME
    state.dialogOpen -> BackAction.CLOSE_DIALOG
    state.selectionActive -> BackAction.CLEAR_SELECTION
    state.folderDepth > 1 -> BackAction.POP_FOLDER
    state.routeDepth > 0 -> BackAction.POP_ROUTE
    !state.isHomeTab -> BackAction.GO_HOME_TAB
    state.exitArmed -> BackAction.EXIT
    else -> BackAction.EXIT_PROMPT
}

/**
 * Android-folder access classification (STORAGE.md §2/§5). Android 11+
 * restricts other apps' Android/data and Android/obb even with
 * MANAGE_EXTERNAL_STORAGE, and SAF cannot grant Android/data itself.
 * This only classifies paths so the UI can be honest — it is not a
 * bypass and grants nothing.
 */
enum class AndroidAccess {
    NORMAL,          // ordinary shared-storage path
    ANDROID_FOLDER,  // the Android/ folder itself or readable parts (media…)
    RESTRICTED,      // Android/data or Android/obb, or anything inside them
}

fun androidAccessOf(path: String): AndroidAccess {
    val segments = path.replace('\\', '/').split('/')
        .map { it.lowercase() }.filter { it.isNotEmpty() }
    for (i in segments.indices) {
        if (segments[i] == "android" && i + 1 < segments.size &&
            (segments[i + 1] == "data" || segments[i + 1] == "obb")
        ) return AndroidAccess.RESTRICTED
    }
    return if ("android" in segments) AndroidAccess.ANDROID_FOLDER
    else AndroidAccess.NORMAL
}

fun isAndroidRestricted(path: String): Boolean =
    androidAccessOf(path) == AndroidAccess.RESTRICTED
