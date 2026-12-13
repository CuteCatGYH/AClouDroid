package app.acloudroid.qwq.ui.design

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import app.acloudroid.qwq.ui.navigation.AppDestination
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add as MiuixAdd
import top.yukonga.miuix.kmp.icon.extended.AddFolder as MiuixAddFolder
import top.yukonga.miuix.kmp.icon.extended.Back as MiuixBack
import top.yukonga.miuix.kmp.icon.extended.ChevronForward as MiuixChevronForward
import top.yukonga.miuix.kmp.icon.extended.Close as MiuixClose
import top.yukonga.miuix.kmp.icon.extended.ContactsCircle as MiuixContactsCircle
import top.yukonga.miuix.kmp.icon.extended.Delete as MiuixDelete
import top.yukonga.miuix.kmp.icon.extended.Download as MiuixDownload
import top.yukonga.miuix.kmp.icon.extended.Edit as MiuixEdit
import top.yukonga.miuix.kmp.icon.extended.Folder as MiuixFolder
import top.yukonga.miuix.kmp.icon.extended.GridView as MiuixGridView
import top.yukonga.miuix.kmp.icon.extended.Image as MiuixImage
import top.yukonga.miuix.kmp.icon.extended.ListView as MiuixListView
import top.yukonga.miuix.kmp.icon.extended.Location as MiuixLocation
import top.yukonga.miuix.kmp.icon.extended.More as MiuixMore
import top.yukonga.miuix.kmp.icon.extended.MoveFile as MiuixMoveFile
import top.yukonga.miuix.kmp.icon.extended.Notes as MiuixNotes
import top.yukonga.miuix.kmp.icon.extended.Refresh as MiuixRefresh
import top.yukonga.miuix.kmp.icon.extended.Settings as MiuixSettings
import top.yukonga.miuix.kmp.icon.extended.Share as MiuixShare
import top.yukonga.miuix.kmp.icon.extended.Sort as MiuixSort
import top.yukonga.miuix.kmp.icon.extended.Tasks as MiuixTasks
import top.yukonga.miuix.kmp.icon.extended.UploadCloud as MiuixUploadCloud

/**
 * Style-aware icon resolver:
 *  - [UiStyle.MIUIX]: authentic HyperOS [MiuixIcons]
 *  - [UiStyle.ONE_UI]: soft rounded-corner One UI iconography (`Icons.Rounded.*`)
 *  - [UiStyle.MATERIAL]: Material 3 filled icons
 */
object AppIcons {

    @Composable
    fun forDestination(destination: AppDestination): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> when (destination) {
            AppDestination.Photos -> MiuixIcons.MiuixImage
            AppDestination.Albums -> MiuixIcons.MiuixUploadCloud
            AppDestination.Drive -> MiuixIcons.MiuixFolder
            AppDestination.Notes -> MiuixIcons.MiuixNotes
            AppDestination.Reminders -> MiuixIcons.MiuixTasks
            AppDestination.FindMy -> MiuixIcons.MiuixLocation
        }

        UiStyle.ONE_UI -> when (destination) {
            AppDestination.Photos -> Icons.Rounded.PhotoLibrary
            AppDestination.Albums -> Icons.Rounded.Backup
            AppDestination.Drive -> Icons.Rounded.Folder
            AppDestination.Notes -> Icons.Rounded.Description
            AppDestination.Reminders -> Icons.Rounded.CheckCircleOutline
            AppDestination.FindMy -> Icons.Rounded.LocationOn
        }

        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> destination.icon
    }

    @Composable
    fun account(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixContactsCircle
        UiStyle.ONE_UI -> Icons.Rounded.AccountCircle
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.AccountCircle
    }

    @Composable
    fun chevronRight(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixChevronForward
        UiStyle.ONE_UI -> Icons.Rounded.ChevronRight
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.ChevronRight
    }

    @Composable
    fun back(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixBack
        UiStyle.ONE_UI -> Icons.AutoMirrored.Rounded.ArrowBack
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.AutoMirrored.Filled.ArrowBack
    }

    @Composable
    fun close(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixClose
        UiStyle.ONE_UI -> Icons.Rounded.Close
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Close
    }

    @Composable
    fun refresh(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixRefresh
        UiStyle.ONE_UI -> Icons.Rounded.Refresh
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Refresh
    }

    @Composable
    fun more(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixMore
        UiStyle.ONE_UI -> Icons.Rounded.MoreVert
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.MoreVert
    }

    @Composable
    fun sort(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixSort
        UiStyle.ONE_UI -> Icons.AutoMirrored.Rounded.Sort
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.AutoMirrored.Filled.Sort
    }

    @Composable
    fun gridView(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixGridView
        UiStyle.ONE_UI -> Icons.Rounded.GridView
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.GridView
    }

    @Composable
    fun listView(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixListView
        UiStyle.ONE_UI -> Icons.AutoMirrored.Rounded.ViewList
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.AutoMirrored.Filled.ViewList
    }

    @Composable
    fun add(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixAdd
        UiStyle.ONE_UI -> Icons.Rounded.Add
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Add
    }

    @Composable
    fun addFolder(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixAddFolder
        UiStyle.ONE_UI -> Icons.Rounded.CreateNewFolder
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.CreateNewFolder
    }

    @Composable
    fun delete(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixDelete
        UiStyle.ONE_UI -> Icons.Rounded.DeleteOutline
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Delete
    }

    @Composable
    fun download(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixDownload
        UiStyle.ONE_UI -> Icons.Rounded.Download
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Download
    }

    @Composable
    fun edit(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixEdit
        UiStyle.ONE_UI -> Icons.Rounded.Edit
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Edit
    }

    @Composable
    fun moveFile(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixMoveFile
        UiStyle.ONE_UI -> Icons.AutoMirrored.Rounded.DriveFileMove
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.AutoMirrored.Filled.DriveFileMove
    }

    @Composable
    fun share(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixShare
        UiStyle.ONE_UI -> Icons.Rounded.Share
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Share
    }

    @Composable
    fun settings(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixIcons.MiuixSettings
        UiStyle.ONE_UI -> Icons.Rounded.Settings
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Settings
    }

    @Composable
    fun search(): ImageVector = when (LocalUiStyle.current) {
        UiStyle.MIUIX, UiStyle.ONE_UI -> Icons.Rounded.Search
        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> Icons.Default.Search
    }
}
