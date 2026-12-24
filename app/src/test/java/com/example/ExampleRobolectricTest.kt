package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.TelemetryData
import com.example.device.DeviceCommandManager
import com.example.device.LocalCommandResult
import com.example.speech.SpeechManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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
    assertEquals("JARVIS", appName)
  }

  // =========================================================================
  // 1. OPEN APP COMMANDS
  // =========================================================================

  @Test
  fun `test open YouTube command`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("open YouTube", "Sir", "JARVIS", telemetry)
    assertTrue("open YouTube must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response mentions YouTube", handled.speechResponse.contains("YouTube", ignoreCase = true))
  }

  @Test
  fun `test open WhatsApp command`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("open WhatsApp", "Sir", "JARVIS", telemetry)
    assertTrue("open WhatsApp must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response mentions WhatsApp", handled.speechResponse.contains("WhatsApp", ignoreCase = true))
  }

  @Test
  fun `test open Chrome command`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("open Chrome", "Sir", "JARVIS", telemetry)
    assertTrue("open Chrome must be handled locally", result is LocalCommandResult.Handled)
  }

  @Test
  fun `test open Settings command`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("open Settings", "Sir", "JARVIS", telemetry)
    assertTrue("open Settings must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response mentions Settings", handled.speechResponse.contains("Settings", ignoreCase = true))
  }

  @Test
  fun `test open Calculator command`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("open Calculator", "Sir", "JARVIS", telemetry)
    assertTrue("open Calculator must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response mentions Calculator", handled.speechResponse.contains("Calculator", ignoreCase = true))
  }

  // =========================================================================
  // 2. YOUTUBE ACTIONS (OPEN vs SEARCH vs PLAY)
  // =========================================================================

  @Test
  fun `test search YouTube for football`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("search YouTube for football", "Sir", "JARVIS", telemetry)
    assertTrue("search YouTube must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response acknowledges searching YouTube for football", handled.speechResponse.contains("football", ignoreCase = true))
  }

  @Test
  fun `test play relaxing music on YouTube`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("play relaxing music on YouTube", "Sir", "JARVIS", telemetry)
    assertTrue("play on YouTube must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response acknowledges playing content", handled.speechResponse.contains("relaxing music", ignoreCase = true))
  }

  // =========================================================================
  // 3. WHATSAPP MESSAGING
  // =========================================================================

  @Test
  fun `test message contact on WhatsApp saying hello`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("message Rahul on WhatsApp saying hello", "Sir", "JARVIS", telemetry)
    assertTrue("WhatsApp message command must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response mentions WhatsApp or recipient", handled.speechResponse.contains("WhatsApp", ignoreCase = true))
  }

  @Test
  fun `test WhatsApp message missing text prompts user`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("send a WhatsApp message to Rahul", "Sir", "JARVIS", telemetry)
    assertTrue("WhatsApp prompt command must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response asks what message to send", handled.speechResponse.contains("what message", ignoreCase = true) || handled.speechResponse.contains("Rahul", ignoreCase = true))
  }

  // =========================================================================
  // 4. WEB AND GOOGLE SEARCH
  // =========================================================================

  @Test
  fun `test open Google command`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("open Google", "Sir", "JARVIS", telemetry)
    assertTrue("open Google must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response mentions Google", handled.speechResponse.contains("Google", ignoreCase = true))
  }

  @Test
  fun `test search Google for weather command`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val result = manager.tryHandleCommand("search Google for weather", "Sir", "JARVIS", telemetry)
    assertTrue("search Google must be handled locally", result is LocalCommandResult.Handled)
    val handled = result as LocalCommandResult.Handled
    assertTrue("Response mentions search", handled.speechResponse.contains("weather", ignoreCase = true))
  }

  // =========================================================================
  // 5. AI FALLBACK (NON-DEVICE QUESTIONS)
  // =========================================================================

  @Test
  fun `test AI question is passed to Gemini engine`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val manager = DeviceCommandManager(context)
    val telemetry = TelemetryData()

    val q1 = manager.tryHandleCommand("what is artificial intelligence?", "Sir", "JARVIS", telemetry)
    assertTrue("General AI question must be passed to generative engine", q1 is LocalCommandResult.NotHandled)

    val q2 = manager.tryHandleCommand("explain quantum computing", "Sir", "JARVIS", telemetry)
    assertTrue("General AI question must be passed to generative engine", q2 is LocalCommandResult.NotHandled)
  }

  // =========================================================================
  // 6. VOICE RECOGNITION LIFECYCLE
  // =========================================================================

  @Test
  fun `test speech manager lifecycle initialization and cancellation`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val speechManager = SpeechManager(context)
    assertNotNull("SpeechManager initializes cleanly", speechManager)
    assertEquals(false, speechManager.isListening.value)
    speechManager.cancel()
    speechManager.destroy()
  }
}
