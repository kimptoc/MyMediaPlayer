package com.example.mymediaplayer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.mymediaplayer.shared.SongMark
import com.example.mymediaplayer.shared.SongMarks
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #541: the open phone app shows marks made in Android Auto, and doesn't undo them. */
@RunWith(RobolectricTestRunner::class)
class MainViewModelSongMarksTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun marksMadeInTheCar_showOnThePhone_andSurviveMarkingThere() {
        val viewModel = MainViewModel(app)

        // As the service does when a button is pressed in the car.
        SongMarks.toggle(app, SongMark.FLAG, "car")
        SongMarks.toggle(app, SongMark.FAVORITE, "car")
        assertEquals(setOf("car"), viewModel.uiState.value.flaggedUris)
        assertEquals(setOf("car"), viewModel.uiState.value.favoriteUris)

        viewModel.toggleFlaggedUri("phone")
        viewModel.toggleFavorite("phone")

        assertEquals(setOf("car", "phone"), SongMarks.read(app, SongMark.FLAG))
        assertEquals(setOf("car", "phone"), SongMarks.read(app, SongMark.FAVORITE))
        assertEquals(setOf("car", "phone"), viewModel.uiState.value.flaggedUris)

        viewModel.toggleFlaggedUri("car")
        assertEquals(setOf("phone"), viewModel.uiState.value.flaggedUris)
        assertEquals(setOf("phone"), MainViewModel(app).uiState.value.flaggedUris)
    }
}
