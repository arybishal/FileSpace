package com.arybishal.filespace

/**
 * One-time file-access setup policy (user feedback 2026-12-25):
 * ask for file access once, right at the start; never nag again;
 * once granted (or skipped) every access prompt/card removes itself.
 * Settings keeps a permission status row only.
 */

/** True when the standalone one-time setup must be shown on this open.
 *  Fresh installs get the setup inside onboarding instead, so this is
 *  only for existing installs that never saw it and have not granted. */
fun shouldShowAccessSetup(
    onboardingDone: Boolean,
    accessSetupDone: Boolean,
    allFilesGranted: Boolean,
): Boolean = onboardingDone && !accessSetupDone && !allFilesGranted

/** True when setup can be marked done silently with nothing shown:
 *  access already granted before the setup was ever displayed. */
fun shouldSilentlyCompleteAccessSetup(
    accessSetupDone: Boolean,
    allFilesGranted: Boolean,
): Boolean = !accessSetupDone && allFilesGranted

/** Browse never carries an access prompt card. Granted, skipped or
 *  not-yet-asked: the card is gone; Settings is the status/grant path. */
fun showBrowseAccessCard(
    accessSetupDone: Boolean,
    allFilesGranted: Boolean,
): Boolean = false

/** Stable retained-scroll key per destination (screen + folder path).
 *  Same destination => same key => same LazyListState => position
 *  restored on back; different folders never share a position. */
fun scrollStateKey(raw: String): String =
    raw.trim().lowercase().replace(Regex("\\s+"), "-").ifEmpty { "root" }
