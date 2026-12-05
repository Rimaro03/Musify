package com.rimaro.musify.ui.album

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.swiperefreshlayout.widget.CircularProgressDrawable
import com.bumptech.glide.Glide
import com.google.android.material.snackbar.Snackbar
import com.rimaro.musify.NavGraphDirections
import com.rimaro.musify.R
import com.rimaro.musify.data.remote.deezer.dto.DeezerAlbum
import com.rimaro.musify.databinding.FragmentAlbumBinding
import com.rimaro.musify.domain.model.TrackUiModel
import com.rimaro.musify.ui.common.PlayButtonState
import com.rimaro.musify.ui.playlist.PlaylistTrackAdapter
import com.rimaro.musify.ui.playlist.SwipeToQueueCallback
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class AlbumFragment : Fragment() {
    private var _binding: FragmentAlbumBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AlbumViewModel by viewModels()

    private lateinit var trackAdapter: PlaylistTrackAdapter
    private lateinit var toolbarTitle: TextView
    private var isToolbarTitleVisible = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAlbumBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        trackAdapter = PlaylistTrackAdapter(
            onTrackClick = { viewModel.playTrack(it.track) },
            onMenuClick = ::showTrackMenu,
            onTrackLongClick = ::showTrackMenu,
            onTrackLikeClick = { viewModel.toggleTrackLike(it.track) }
        )
        binding.albumTrackRv.adapter = trackAdapter
        binding.albumTrackRv.layoutManager = LinearLayoutManager(requireContext())
        setupSwipe()

        binding.albumShuffleBtn.setOnClickListener { viewModel.toggleShuffle() }
        binding.albumPlayBtn.setOnClickListener { viewModel.togglePlayButton() }
        binding.albumLikeBtn.setOnClickListener { viewModel.toggleSaved() }

        toolbarTitle = requireActivity().findViewById(R.id.toolbar_title)
        toolbarTitle.isVisible = true
        toolbarTitle.alpha = 0f
        binding.albumContainer.setOnScrollChangeListener(
            NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, _ ->
                updateToolbarTitleVisibility(scrollY)
            }
        )

        observeUiState()
        observeShuffleMode()
        observePlayButton()
        observeSaved()
    }

    private fun showTrackMenu(trackModel: TrackUiModel) {
        // No playlist id: "remove from playlist" doesn't apply to album tracks
        findNavController().navigate(
            NavGraphDirections.actionGlobalTrackOptionsSheet(trackModel.track.id, null)
        )
    }

    private fun setupSwipe() {
        val queueIcon = ContextCompat.getDrawable(requireContext(), R.drawable.low_priority_24px)
        val swipeCallback = SwipeToQueueCallback(
            adapter = trackAdapter,
            onSwiped = { track -> viewModel.playNext(track) },
            queueIcon = queueIcon,
            requireContext()
        )
        ItemTouchHelper(swipeCallback).attachToRecyclerView(binding.albumTrackRv)
    }

    private fun observeUiState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    binding.albumProgress.isVisible = state is AlbumUiState.Loading
                    binding.albumContainer.isVisible = state is AlbumUiState.Success

                    when (state) {
                        is AlbumUiState.Success -> {
                            setupAlbumHeader(state.album, state.trackList)
                            trackAdapter.submitList(state.trackList)
                        }
                        is AlbumUiState.Error ->
                            Snackbar.make(binding.root, state.message, Snackbar.LENGTH_LONG).show()
                        AlbumUiState.Loading -> {}
                    }
                }
            }
        }
    }

    private fun setupAlbumHeader(album: DeezerAlbum, trackModels: List<TrackUiModel>) {
        Glide.with(this)
            .load(album.coverXl)
            .centerCrop()
            .into(binding.albumCover)

        binding.albumTitle.text = album.title
        binding.albumArtist.text = album.artist?.name.orEmpty()
        binding.albumArtist.isVisible = album.artist != null

        val year = album.releaseDate?.take(4)
        binding.albumYear.text = year
        binding.albumYear.isVisible = !year.isNullOrEmpty()
        binding.albumYearDot.isVisible = !year.isNullOrEmpty()

        binding.albumTrackCount.text = getString(R.string.track_count, trackModels.size)

        val totalMillis = trackModels.sumOf { it.track.durationMs }
        val hours = totalMillis / 3_600_000
        val minutes = (totalMillis % 3_600_000) / 60_000
        binding.albumTrackHr.text = getString(R.string.track_hours, hours)
        binding.albumTrackHr.isVisible = hours > 0
        binding.albumTrackMin.text = getString(R.string.track_mins, minutes)
    }

    private fun observeShuffleMode() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.shuffleEnabled.collect { enabled ->
                    binding.albumShuffleBtn.setImageResource(
                        if (enabled) androidx.media3.session.R.drawable.media3_icon_shuffle_on
                        else androidx.media3.session.R.drawable.media3_icon_shuffle_off
                    )
                }
            }
        }
    }

    private fun observeSaved() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.isSaved.collect { saved ->
                    binding.albumLikeBtn.setImageResource(
                        if (saved) R.drawable.favorite_fil_24px
                        else androidx.media3.session.R.drawable.media3_icon_heart_unfilled
                    )
                }
            }
        }
    }

    private fun observePlayButton() {
        val progressDrawable = CircularProgressDrawable(requireContext()).apply {
            setStyle(CircularProgressDrawable.DEFAULT)
            setColorSchemeColors(Color.BLACK)
            strokeWidth = 10f
            centerRadius = 0f
            start()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.playButtonState.collect { buttonState ->
                    binding.albumPlayBtn.icon = when (buttonState) {
                        PlayButtonState.Buffering -> progressDrawable
                        PlayButtonState.PlayingThis ->
                            AppCompatResources.getDrawable(requireContext(), R.drawable.pause_24px)
                        PlayButtonState.Idle, PlayButtonState.PlayingOther ->
                            AppCompatResources.getDrawable(requireContext(), R.drawable.play_arrow_24px)
                    }
                }
            }
        }
    }

    private fun updateToolbarTitleVisibility(scrollY: Int) {
        val shouldShow = scrollY >= binding.albumTitle.bottom
        if (shouldShow != isToolbarTitleVisible) {
            isToolbarTitleVisible = shouldShow
            animateToolbarTitle(shouldShow)
        }
    }

    private fun animateToolbarTitle(show: Boolean) {
        toolbarTitle.animate()
            .alpha(if (show) 1f else 0f)
            .setDuration(150)
            .withStartAction {
                if (show) {
                    toolbarTitle.text = binding.albumTitle.text
                    toolbarTitle.visibility = View.VISIBLE
                }
            }
            .withEndAction {
                if (!show) toolbarTitle.visibility = View.INVISIBLE
            }
            .start()
    }

    override fun onDestroyView() {
        toolbarTitle.animate().cancel()
        toolbarTitle.text = ""
        toolbarTitle.alpha = 0f
        toolbarTitle.visibility = View.GONE
        _binding = null
        super.onDestroyView()
    }
}
