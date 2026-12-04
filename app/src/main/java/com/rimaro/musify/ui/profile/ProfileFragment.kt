package com.rimaro.musify.ui.profile

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rimaro.musify.NavGraphDirections
import com.rimaro.musify.R
import com.rimaro.musify.databinding.FragmentProfileBinding
import com.rimaro.musify.databinding.ItemProfileStatBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

@AndroidEntryPoint
class ProfileFragment : Fragment(), MenuProvider {
    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ProfileViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val menuHost: MenuHost = requireActivity()
        menuHost.addMenuProvider(this, viewLifecycleOwner, Lifecycle.State.RESUMED)

        setupStatTiles()
        setupLanguageSelector()
        observeUiState()
    }

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
        menuInflater.inflate(R.menu.menu_profile_fragment, menu)
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        return when (menuItem.itemId) {
            R.id.profile_logout -> {
                confirmLogout()
                true
            }
            else -> false
        }
    }

    private fun setupStatTiles() {
        bindStatTile(binding.statLiked, R.drawable.favorite_24px, R.string.liked_songs)
        bindStatTile(binding.statPlaylists, R.drawable.queue_music_24px, R.string.playlists)
        bindStatTile(binding.statArtists, R.drawable.artist_24px, R.string.artists_followed)
        bindStatTile(binding.statAlbums, R.drawable.album_24px, R.string.albums_saved)
        bindStatTile(binding.statPlaylistTracks, R.drawable.music_note_2_24px, R.string.tracks_in_your_playlists)
    }

    private fun bindStatTile(
        tile: ItemProfileStatBinding,
        @DrawableRes icon: Int,
        @StringRes label: Int
    ) {
        tile.statIcon.setImageResource(icon)
        tile.statLabel.setText(label)
    }

    private fun setupLanguageSelector() {
        val tags = viewModel.availableLanguages
        // Each language is shown by its own name ("English", "Italiano", ...)
        val names = tags.map { tag ->
            val locale = Locale.forLanguageTag(tag)
            locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
        }
        binding.profileLanguage.setAdapter(
            ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, names)
        )
        binding.profileLanguage.setText(names[tags.indexOf(viewModel.currentLanguage())], false)
        binding.profileLanguage.setOnItemClickListener { _, _, position, _ ->
            viewModel.setLanguage(tags[position])
        }
    }

    private fun observeUiState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    binding.profileProgress.visibility =
                        if (state is ProfileUiState.Loading) View.VISIBLE else View.GONE
                    binding.profileContent.visibility =
                        if (state is ProfileUiState.Success) View.VISIBLE else View.GONE

                    when (state) {
                        is ProfileUiState.Success -> render(state)
                        ProfileUiState.SignedOut -> navigateToAuth()
                        ProfileUiState.Loading -> {}
                    }
                }
            }
        }
    }

    private fun render(state: ProfileUiState.Success) {
        val user = state.user
        binding.profileName.text = user.displayName
        binding.profileEmail.text = user.email

        binding.profileMemberSince.visibility =
            if (user.memberSince != null) View.VISIBLE else View.GONE
        user.memberSince?.let {
            val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))
            binding.profileMemberSince.text = getString(R.string.member_since, date)
        }

        Glide.with(this)
            .load(user.photoUrl)
            .placeholder(R.drawable.account_circle_24px)
            .error(R.drawable.account_circle_24px)
            .into(binding.profileAvatar)

        val stats = state.stats
        val numbers = NumberFormat.getIntegerInstance()
        binding.statLiked.statValue.text = numbers.format(stats.likedTracks)
        binding.statPlaylists.statValue.text = numbers.format(stats.playlists)
        binding.statArtists.statValue.text = numbers.format(stats.followedArtists)
        binding.statAlbums.statValue.text = numbers.format(stats.savedAlbums)
        binding.statPlaylistTracks.statValue.text = numbers.format(stats.playlistTracks)
    }

    private fun confirmLogout() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.logout_confirm_title)
            .setMessage(R.string.logout_confirm_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.logout) { _, _ ->
                viewModel.logout()
                navigateToAuth()
            }
            .show()
    }

    private fun navigateToAuth() {
        val navController = findNavController()
        if (navController.currentDestination?.id == R.id.profileFragment) {
            navController.navigate(NavGraphDirections.actionGlobalAuthCheckFragment())
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
