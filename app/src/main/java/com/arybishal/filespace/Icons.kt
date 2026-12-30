package com.arybishal.filespace

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.ViewCompact
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Recycling
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Official Google Material icons (Material Symbols, Rounded style,
 * Apache-2.0) via androidx.compose.material:material-icons-extended
 * (+ icons-core, which Material 3 already brings). Replaces the
 * hand-drawn geometric set from v0.1.0 at the user's request.
 * One consistent Rounded family everywhere; folder tint stays teal
 * at the call sites (DESIGN.md). Launcher icon unchanged.
 */
object FsIcons {
    val Home: ImageVector = Icons.Rounded.Home
    val Folder: ImageVector = Icons.Rounded.Folder
    val FolderOpen: ImageVector = Icons.Rounded.FolderOpen
    val Cloud: ImageVector = Icons.Rounded.Cloud
    val Storage: ImageVector = Icons.Rounded.Storage
    val Settings: ImageVector = Icons.Rounded.Settings
    val Search: ImageVector = Icons.Rounded.Search
    val Swap: ImageVector = Icons.Rounded.SwapHoriz
    val More: ImageVector = Icons.Rounded.MoreVert
    val MoreH: ImageVector = Icons.Rounded.MoreHoriz
    val Back: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack
    val Close: ImageVector = Icons.Rounded.Close
    val Check: ImageVector = Icons.Rounded.Check
    val Plus: ImageVector = Icons.Rounded.Add
    val Star: ImageVector = Icons.Rounded.Star
    val Clock: ImageVector = Icons.Rounded.History
    val Image: ImageVector = Icons.Rounded.Image
    val Video: ImageVector = Icons.Rounded.Movie
    val Audio: ImageVector = Icons.Rounded.Audiotrack
    val Doc: ImageVector = Icons.Rounded.Description
    val Sheet: ImageVector = Icons.Rounded.TableChart
    val Slides: ImageVector = Icons.Rounded.Slideshow
    val Archive: ImageVector = Icons.Rounded.FolderZip
    val Apk: ImageVector = Icons.Rounded.Android
    val Android: ImageVector = Icons.Rounded.Android
    val Code: ImageVector = Icons.Rounded.Code
    val TextFile: ImageVector = Icons.Rounded.Article
    val Unknown: ImageVector = Icons.Rounded.InsertDriveFile
    val Download: ImageVector = Icons.Rounded.Download
    val Upload: ImageVector = Icons.Rounded.Upload
    val Share: ImageVector = Icons.Rounded.Share
    val Send: ImageVector = Icons.Rounded.IosShare
    val EditNote: ImageVector = Icons.Rounded.EditNote
    val Gallery: ImageVector = Icons.Rounded.PhotoLibrary
    val Heart: ImageVector = Icons.Rounded.Favorite
    val HeartBorder: ImageVector = Icons.Rounded.FavoriteBorder
    val Scissors: ImageVector = Icons.Rounded.ContentCut
    val Cast: ImageVector = Icons.Rounded.Cast
    val Rotate: ImageVector = Icons.Rounded.ScreenRotation
    val Volume: ImageVector = Icons.Rounded.VolumeUp
    val VolumeOff: ImageVector = Icons.Rounded.VolumeOff
    val Copy: ImageVector = Icons.Rounded.ContentCopy
    val Move: ImageVector = Icons.Rounded.DriveFileMove
    val Trash: ImageVector = Icons.Rounded.Delete
    val Edit: ImageVector = Icons.Rounded.Edit
    val Info: ImageVector = Icons.Rounded.Info
    val Sort: ImageVector = Icons.AutoMirrored.Rounded.Sort
    val Grid: ImageVector = Icons.Rounded.GridView
    val ListIcon: ImageVector = Icons.Rounded.ViewList
    val Eye: ImageVector = Icons.Rounded.Visibility
    val Lock: ImageVector = Icons.Rounded.Lock
    val Refresh: ImageVector = Icons.Rounded.Refresh
    val Play: ImageVector = Icons.Rounded.PlayArrow
    val Pause: ImageVector = Icons.Rounded.Pause
    val ChevronR: ImageVector = Icons.Rounded.ChevronRight
    val ChevronL: ImageVector = Icons.Rounded.ChevronLeft
    val Minus: ImageVector = Icons.Rounded.Remove
    val FitWidth: ImageVector = Icons.Rounded.FitScreen
    val Fullscreen: ImageVector = Icons.Rounded.Fullscreen
    val FullscreenExit: ImageVector = Icons.Rounded.FullscreenExit
    val SdCard: ImageVector = Icons.Rounded.SdCard
    val Usb: ImageVector = Icons.Rounded.Usb
    val Phone: ImageVector = Icons.Rounded.Smartphone
    val Paste: ImageVector = Icons.Rounded.ContentPaste
    val OpenWith: ImageVector = Icons.Rounded.OpenInNew
    val Bookmark: ImageVector = Icons.Rounded.Bookmark
    val Filter: ImageVector = Icons.Rounded.FilterList
    val Warning: ImageVector = Icons.Rounded.Warning
    val Wifi: ImageVector = Icons.Rounded.Wifi
    val Chart: ImageVector = Icons.Rounded.BarChart
    val SelectAll: ImageVector = Icons.Rounded.SelectAll
    val ArchiveBox: ImageVector = Icons.Rounded.Archive
    val Palette: ImageVector = Icons.Rounded.Palette
    val DarkMode: ImageVector = Icons.Rounded.DarkMode
    val Wallpaper: ImageVector = Icons.Rounded.Wallpaper
    val Contrast: ImageVector = Icons.Rounded.Contrast
    val Compact: ImageVector = Icons.Rounded.ViewCompact

    val Tune: ImageVector = Icons.Rounded.Tune

    val CreateNewFolder: ImageVector = Icons.Rounded.CreateNewFolder

    val RestoreFromTrash: ImageVector = Icons.Rounded.RestoreFromTrash

    val Recycling: ImageVector = Icons.Rounded.Recycling

    val ArrowDropDown: ImageVector = Icons.Rounded.ArrowDropDown

    // Photo editor (v0.4.2)
    val Undo: ImageVector = Icons.Rounded.Undo
    val Redo: ImageVector = Icons.Rounded.Redo
    val Crop: ImageVector = Icons.Rounded.Crop
    val RotateLeft: ImageVector = Icons.Rounded.RotateLeft
    val RotateRight: ImageVector = Icons.Rounded.RotateRight
    val Flip: ImageVector = Icons.Rounded.Flip
    val TextFields: ImageVector = Icons.Rounded.TextFields
    val AutoFix: ImageVector = Icons.Rounded.AutoFixHigh
    val PhotoFilter: ImageVector = Icons.Rounded.PhotoFilter
    val Reset: ImageVector = Icons.Rounded.RestartAlt
    val Save: ImageVector = Icons.Rounded.Save
    val Straighten: ImageVector = Icons.Rounded.Straighten
    val Emoji: ImageVector = Icons.Rounded.EmojiEmotions
    val AspectRatio: ImageVector = Icons.Rounded.AspectRatio
    val Compare: ImageVector = Icons.Rounded.Compare

    fun forKind(kind: FileKind): ImageVector = when (kind) {
        FileKind.FOLDER -> Folder
        FileKind.IMAGE -> Image
        FileKind.VIDEO -> Video
        FileKind.AUDIO -> Audio
        FileKind.PDF -> Doc
        FileKind.DOCUMENT -> Doc
        FileKind.SPREADSHEET -> Sheet
        FileKind.PRESENTATION -> Slides
        FileKind.ARCHIVE -> Archive
        FileKind.APK -> Apk
        FileKind.CODE -> Code
        FileKind.TEXT -> TextFile
        FileKind.UNKNOWN -> Unknown
    }
}
