package tv.obsidian.home.ui

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.obsidian.home.App
import tv.obsidian.home.data.Config
import tv.obsidian.home.data.Folder
import tv.obsidian.home.data.Title

enum class Tab(val label: String) { HOME("Home"), CINEMA("Cinema"), SPORTS("Sports"), MUSIC("Music"), APPS("Apps"), SETTINGS("Settings") }

sealed class Dialog {
    data class AppMenu(val pkg: String, val inFolder: String? = null) : Dialog()
    data class OpenFolder(val id: String) : Dialog()
    data class TitleInfo(val title: Title, val inLibrary: Boolean) : Dialog()
    object Debloat : Dialog()
    object Restore : Dialog()
    data class Report(val heading: String, val lines: List<String>) : Dialog()
}

class UiModel(private val scope: CoroutineScope) {
    var clean by mutableStateOf(App.config.value.clean.enabled && App.config.value.clean.startInClean)
    var tab by mutableStateOf(Tab.HOME)
    var tint by mutableStateOf<Color?>(null)
    var focusedPkg by mutableStateOf<String?>(null)
    var dialog by mutableStateOf<Dialog?>(null)
    var focusedTitle by mutableStateOf<Title?>(null)
    /** Full-screen art behind the home page (a backdrop for whatever's focused), null = the photo. */
    var heroArt by mutableStateOf<String?>(null)
    /** Full-screen now playing (vinyl / lyrics), opened from the Music tab. */
    var player by mutableStateOf<PlayerMode?>(null)
    /** Bumped whenever the home page should grab focus again. */
    var homeEpoch by mutableIntStateOf(0)
    var lastInput = SystemClock.uptimeMillis()

    fun goHome() {
        dialog = null
        player = null
        clean = false
        tab = Tab.HOME
        homeEpoch++
        lastInput = SystemClock.uptimeMillis()
    }

    fun focusApp(pkg: String) {
        focusedPkg = pkg
        focusedTitle = null
    }

    fun focusTitle(t: Title) {
        focusedTitle = t
        focusedPkg = null
    }

    fun clearFocus() {
        focusedPkg = null
        focusedTitle = null
    }

    fun launch(pkg: String) {
        App.apps.launch(pkg)
    }
}

/** Edits to the dock, folders and app names. */
object Ops {
    private fun folderKey(id: String) = "folder:$id"

    fun moveFavorite(entry: String, delta: Int) = App.config.update { c ->
        val list = c.favorites.toMutableList()
        val i = list.indexOf(entry)
        if (i < 0) return@update c
        val j = (i + delta).coerceIn(0, list.lastIndex)
        list.removeAt(i)
        list.add(j, entry)
        c.copy(favorites = list)
    }

    fun toggleFavorite(pkg: String) = App.config.update { c ->
        if (pkg in c.favorites) c.copy(favorites = c.favorites - pkg) else c.copy(favorites = c.favorites + pkg)
    }

    fun setHidden(pkg: String, hidden: Boolean) = App.config.update { c ->
        c.copy(hidden = if (hidden) (c.hidden + pkg).distinct() else c.hidden - pkg, favorites = if (hidden) c.favorites - pkg else c.favorites)
    }

    fun rename(pkg: String, name: String) = App.config.update { c ->
        c.copy(renamed = if (name.isBlank()) c.renamed - pkg else c.renamed + (pkg to name.trim()))
    }

    /** Moves an app into a folder (a new one when [folderId] is null). */
    fun moveToFolder(pkg: String, folderId: String?) = App.config.update { c ->
        val stripped = stripFromFolders(c, pkg)
        val folders = stripped.folders.toMutableList()
        var favorites = stripped.favorites
        if (folderId == null) {
            val id = System.currentTimeMillis().toString(36)
            folders += Folder(id, "Folder ${folders.size + 1}", listOf(pkg))
            val at = favorites.indexOf(pkg).takeIf { it >= 0 } ?: favorites.size
            favorites = favorites.toMutableList().apply { remove(pkg); add(at.coerceAtMost(size), folderKey(id)) }
        } else {
            val i = folders.indexOfFirst { it.id == folderId }
            if (i >= 0) folders[i] = folders[i].copy(apps = folders[i].apps + pkg)
            favorites = favorites - pkg
        }
        stripped.copy(folders = folders, favorites = favorites)
    }

    fun removeFromFolder(pkg: String) = App.config.update { c ->
        val s = stripFromFolders(c, pkg)
        s.copy(favorites = if (pkg in s.favorites) s.favorites else s.favorites + pkg)
    }

    private fun stripFromFolders(c: Config, pkg: String): Config {
        val folders = c.folders.map { it.copy(apps = it.apps - pkg) }
        val empty = folders.filter { it.apps.isEmpty() }.map { folderKey(it.id) }.toSet()
        return c.copy(folders = folders.filter { it.apps.isNotEmpty() }, favorites = c.favorites.filter { it !in empty })
    }

    fun folderOf(c: Config, pkg: String): Folder? = c.folders.firstOrNull { pkg in it.apps }
}
