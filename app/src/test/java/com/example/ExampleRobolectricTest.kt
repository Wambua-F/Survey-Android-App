package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.viewmodel.SurveyViewModel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Surveyor Calc", appName)
  }

  @Test
  fun `test generateCsvContent returns correct headers and content`() {
    val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = SurveyViewModel(context)
    val csv = viewModel.generateCsvContent()
    
    assert(csv.contains("SurveyPro Precision"))
    assert(csv.contains("=== SAVED SURVEY POINTS ==="))
    assert(csv.contains("=== LATEST CALCULATED RESULTS ==="))
  }
}
