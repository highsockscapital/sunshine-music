/*
 *     Copyright (C) 2024 Akane Foundation
 *
 *     Gramophone is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     Gramophone is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.akanework.gramophone.ui.fragments

import android.content.ContentUris
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.appbar.CollapsingToolbarLayout
import com.google.android.material.appbar.MaterialToolbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted.Companion.WhileSubscribed
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import org.akanework.gramophone.R
import org.akanework.gramophone.logic.enableEdgeToEdgePaddingListener
import org.akanework.gramophone.logic.ui.MyRecyclerView
import org.akanework.gramophone.logic.utils.flows.PauseManagingSharedFlow.Companion.sharePauseableIn
import org.akanework.gramophone.logic.utils.flows.provideReplayCacheInvalidationManager
import org.akanework.gramophone.ui.MainActivity
import org.akanework.gramophone.ui.adapters.SongAdapter
import org.akanework.gramophone.ui.adapters.Sorter
import uk.akane.libphonograph.dynamicitem.Favorite
import uk.akane.libphonograph.dynamicitem.RecentlyAdded

/**
 * GeneralSubFragment:
 *   Inherited from [BaseFragment]. Sub fragment of all
 * possible item types. TODO: Artist / AlbumArtist
 *
 * @see BaseFragment
 * @author AkaneTan, nift4
 */
class GeneralSubFragment : BaseFragment(true) {
    companion object {
        private const val TAG = "GeneralSubFragment"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {

        lateinit var itemList: Flow<List<MediaItem>?>

        val rootView = inflater.inflate(R.layout.fragment_general_sub, container, false)
        val topAppBar = rootView.findViewById<MaterialToolbar>(R.id.topAppBar)
        val collapsingToolbarLayout =
            rootView.findViewById<CollapsingToolbarLayout>(R.id.collapsingtoolbar)
        val recyclerView = rootView.findViewById<MyRecyclerView>(R.id.recyclerview)
        val appBarLayout = rootView.findViewById<AppBarLayout>(R.id.appbarlayout)
        appBarLayout.enableEdgeToEdgePaddingListener()

        val bundle = requireArguments()
        val itemType = bundle.getInt("Item")
        val id = bundle.getString("Id")?.toLong()

        val title: Flow<String>
        var rawOrderExposed: Sorter.Type? = null
        var isPlainPlaylist = false

        when (itemType) {
            R.id.album -> {
                val item = mainActivity.reader.albumListFlow.map { it.find { it.id == id } }
                title = item.map { it?.title ?: requireContext().getString(R.string.unknown_album) }
                itemList = item.map { it?.songList }
                rawOrderExposed = Sorter.Type.ByAlbumTitleAscending
            }

            /*R.id.artist -> {
                val item = libraryViewModel.artistItemList.value!![position]
                title = item.title ?: requireContext().getString(R.string.unknown_artist)
                itemList = item.songList
            } TODO */

            R.id.genre -> {
                // Genres
                val item = mainActivity.reader.genreListFlow.map { it.find { it.id == id } }
                title = item.map { it?.title ?: requireContext().getString(R.string.unknown_genre) }
                itemList = item.map { it?.songList }
            }

            R.id.date -> {
                // Dates
                val item = mainActivity.reader.dateListFlow.map { it.find { it.id == id } }
                title = item.map { it?.title ?: requireContext().getString(R.string.unknown_year) }
                itemList = item.map { it?.songList }
            }

            /*R.id.album_artist -> {
                // Album artists
                val item = libraryViewModel.albumArtistItemList.value!![position]
                title = item.title ?: requireContext().getString(R.string.unknown_artist)
                itemList = item.songList
            } TODO */

            R.id.playlist -> {
                // Playlists
                val clazz = arguments?.getString("Class") ?: "null"
                val item = mainActivity.reader.playlistListFlow.map {
                    it.find { if (id != null) it.id == id else it.javaClass.name == clazz }
                }
                    .provideReplayCacheInvalidationManager()
                    .sharePauseableIn(
                        CoroutineScope(Dispatchers.Default),
                        WhileSubscribed(),
                        replay = 1
                    )
                title = item.map {
                    if (it is RecentlyAdded) {
                        requireContext().getString(R.string.recently_added)
                    } else if (it is Favorite) {
                        requireContext().getString(R.string.playlist_favourite)
                    } else {
                        it?.title ?: (requireContext().getString(R.string.unknown_playlist)
                                + if (it != null) " (${it.id} - ${it.path})" else "")
                    }
                }
                itemList = item.map { it?.songList }
                rawOrderExposed = Sorter.Type.NaturalOrder
                // Sunshine Music: the playlist actions live on the playlist screen only, and
                // are wired up after the adapter exists. See setUpPlaylistMenu.
                //
                // An exclusion list, not `clazz == Playlist::class.java.name`. An exact
                // class-name match silently switched the menu off on the ACTION_VIEW deep-link
                // path, which opens this screen without a Class argument at all, and it would
                // break again for any future Playlist subclass. Only the two synthetic
                // playlists are excluded because they are not editable playlists.
                isPlainPlaylist = clazz != Favorite::class.java.name &&
                    clazz != RecentlyAdded::class.java.name
            }

            else -> throw IllegalArgumentException()
        }

        val sharedTitle = title.sharePauseableIn(lifecycleScope + Dispatchers.Default,
            WhileSubscribed(), replay = 1)
        lifecycleScope.launch(Dispatchers.Default) {
            sharedTitle.collect {
                withContext(Dispatchers.Main) {
                    // Show title text.
                    collapsingToolbarLayout.title = it
                }
            }
        }

        val songAdapter =
            SongAdapter(
                this,
                sharedTitle,
                itemList,
                rawOrderExposed = rawOrderExposed,
                isSubFragment = itemType
            )

        recyclerView.enableEdgeToEdgePaddingListener()
        recyclerView.setAppBar(appBarLayout)
        recyclerView.adapter = songAdapter.concatAdapter

        // Build FastScroller.
        recyclerView.fastScroll(songAdapter, songAdapter.itemHeightHelper)

        if (isPlainPlaylist) {
            setUpPlaylistMenu(topAppBar, collapsingToolbarLayout, id)
        }

        topAppBar.setNavigationOnClickListener {
            requireActivity().supportFragmentManager.popBackStack()
        }

        return rootView
    }

    /**
     * The toolbar is passed in rather than looked up. This runs from onCreateView, and the
     * fragment's view is not published until onCreateView returns, so requireView() throws
     * "did not return a View from onCreateView()" right here. onCreateView already holds the
     * real, inflated toolbar, so there is no reason to go back through the fragment for it.
     */
    private fun setUpPlaylistMenu(
        topAppBar: MaterialToolbar,
        collapsingToolbarLayout: CollapsingToolbarLayout,
        playlistId: Long?
    ) {
        topAppBar.inflateMenu(R.menu.playlist_subfragment_menu)
        topAppBar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.edit -> {
                    mainActivity.startFragment(PlaylistEditFragment()) {
                        putString("Id", playlistId?.toString())
                    }
                    true
                }

                R.id.add_songs -> {
                    val pid = playlistId
                    if (pid != null) {
                        val uri = ContentUris.withAppendedId(
                            @Suppress("deprecation")
                            MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI, pid
                        )
                        // The picker resolves the playlist's current songs itself, so that it
                        // can start marking immediately and fill in the already-present set
                        // afterwards instead of blocking on the library flow here.
                        mainActivity.startFragment(AddSongsFragment()) {
                            putString("Uri", uri.toString())
                            putString("Id", pid.toString())
                            putString("Title", collapsingToolbarLayout.title?.toString())
                        }
                    }
                    true
                }

                else -> false
            }
        }
    }
}
