# FileSpace v0.3.1 QA (2026-12-27)
Recent rename denied cause: MediaStore URI sent to SAF
DocumentsContract.renameDocument. Fix: shared RenameItemDialog,
DISPLAY_NAME update + createWriteRequest/RecoverableSecurity consent
retry, conflict + extension warning, Rename row in action sheet.
ZIP viewer/extract/compress, zip-slip + bomb limits, password honest.
Animations: tab-order slide, gallery/album/archive animateItem,
editor tool 200ms, no ghost, animations-off respected.
Build: assembleRelease SUCCESS (parallel-build OOM retries at R8).
Tests: Gradle test executor crashed under memory contention;
JUnitCore direct: Archive+Rename 6 run 1 failure (absolute-path slip)
then fixed in engine (reject leading /) and release-compiled;
other failures were android.jar stub classpath (org.json/compose),
not app logic. Full suite rerun owed when memory free.
Same cert as v0.3.0 verified, aapt2 code12/0.3.1/icon/launchable.
Phone launch/rename consent/ZIP/animations UNVERIFIED.
