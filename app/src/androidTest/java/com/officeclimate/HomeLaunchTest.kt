package com.officeclimate

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.home.FactoryRegistry
import com.google.home.Home
import com.google.home.HomeConfig
import com.google.home.matter.standard.*
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * Runtime tests. CI runs them on an emulator twice: against the real build (must pass)
 * and against a negative-control build pinned to coroutines 1.10.2 (must fail). A test that
 * cannot fail on the known-bad build proves nothing, so CI checks both outcomes.
 */
@RunWith(AndroidJUnit4::class)
class HomeLaunchTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    /** Exercises the exact interface static method the SDK calls, through ART linkage. */
    @Test fun coroutineAbiRequiredBySdkIsPresent() {
        assertNull(SdkRuntimeProbe.summary(), SdkRuntimeProbe.missing())
        val mutex = Class.forName("kotlinx.coroutines.sync.MutexKt")
            .getMethod("Mutex", Boolean::class.javaPrimitiveType).invoke(null, true)
        val mutexClass = Class.forName("kotlinx.coroutines.sync.Mutex")
        mutexClass.getMethod("unlock\$default", mutexClass, Any::class.java, Int::class.javaPrimitiveType, Any::class.java)
            .invoke(null, mutex, null, 1, null)
        assertFalse(mutexClass.getMethod("isLocked").invoke(mutex) as Boolean)
    }

    /**
     * Starts the real Google Home client (no account, no consent) and captures every exception
     * thrown on background threads for 10 s. Fails on any LinkageError (NoSuchMethodError etc.).
     * Bypasses the app's Play-services version gate so it also runs on the emulator.
     */
    @Test fun sdkClientInitialisesWithoutLinkageError() {
        val caught = Collections.synchronizedList(mutableListOf<Throwable>())
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> caught.add(e) }
        try {
            HomeDiagnostics.clear(context)
            Home.getClient(context, HomeConfig(
                coroutineContext = Dispatchers.IO,
                factoryRegistry = FactoryRegistry(
                    traits = listOf(TemperatureMeasurement, RelativeHumidityMeasurement, OnOff),
                    types = listOf(TemperatureSensorDevice, HumiditySensorDevice, OnOffPluginUnitDevice)
                )
            ))
            android.os.SystemClock.sleep(10_000)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        val linkage = caught.filter { t -> generateSequence(t) { it.cause }.any { it is LinkageError } }
        assertTrue("SDK background linkage failure:\n" + linkage.joinToString("\n\n") { HomeDiagnostics.describe(context, "test", it) }, linkage.isEmpty())
        caught.forEach { println("OC-NONFATAL " + HomeDiagnostics.describe(context, "test", it)) }
    }

    @Test fun nativeScreenOpensWithoutRecordingAFailure() {
        HomeDiagnostics.clear(context)
        ActivityScenario.launch(HomeConnectionActivity::class.java).use { scenario ->
            scenario.onActivity { assertFalse(it.isFinishing) }
            android.os.SystemClock.sleep(5_000)
            scenario.onActivity { assertFalse(it.isFinishing) }
        }
        assertEquals("A diagnostic was recorded during launch", "", HomeDiagnostics.previous(context))
    }

    /** Calls the real weather service, so a changed format shows up here and not on the phone. */
    @Test fun outsideTemperatureComesFromTheLiveService() {
        val reply = org.json.JSONObject(OutdoorWeather.search("London"))
        assertTrue("Weather search failed: " + reply.optString("detail"), reply.has("places"))
        val first = reply.getJSONArray("places").getJSONObject(0)
        assertTrue(first.toString(), first.getString("name").contains("United Kingdom"))
        try {
            assertTrue(OutdoorWeather.setPlace(context, first.getString("name"), first.getDouble("lat"), first.getDouble("lon")))
            OutdoorWeather.refresh(context)
            assertNotNull(OutdoorWeather.status(context), OutdoorWeather.current(context))
            assertTrue(OutdoorWeather.label(context).startsWith("Outside "))
        } finally { OutdoorWeather.clear(context) }
    }

    /** The outside reading must fit at each widget's smallest usual size without losing a line. */
    @Test fun widgetsFitWithOutsideTemperature() {
        val d = context.resources.displayMetrics.density
        for ((layout, w, h) in listOf(Triple(R.layout.widget,140,132), Triple(R.layout.widget_wide,280,60), Triple(R.layout.widget_dashboard,280,132))) {
            val v = android.view.LayoutInflater.from(context).inflate(layout, android.widget.FrameLayout(context), false)
            fun set(id: Int, text: String) = v.findViewById<android.widget.TextView>(id)?.let { it.text = text; it.visibility = android.view.View.VISIBLE }
            set(R.id.widget_value,"17.4°C"); set(R.id.widget_outside,"Outside -10°"); set(R.id.widget_target,"Target 19.0°C"); set(R.id.widget_detail,"Checked 11:47")
            // Spacers only share out leftover height, so they do not count towards what is needed.
            val root = v as android.widget.LinearLayout
            if (root.orientation == android.widget.LinearLayout.VERTICAL) for (i in 0 until root.childCount) {
                val c = root.getChildAt(i)
                if ((c.layoutParams as android.widget.LinearLayout.LayoutParams).weight > 0f) c.visibility = android.view.View.GONE
            }
            val exact = android.view.View.MeasureSpec.EXACTLY
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec((w*d).toInt(),exact), android.view.View.MeasureSpec.makeMeasureSpec(0,android.view.View.MeasureSpec.UNSPECIFIED))
            assertTrue("${context.resources.getResourceEntryName(layout)} needs ${v.measuredHeight/d}dp of ${h}dp", v.measuredHeight <= h*d)
            for (id in listOf(R.id.widget_value,R.id.widget_outside,R.id.widget_target,R.id.widget_detail)) {
                val t = v.findViewById<android.widget.TextView>(id)
                assertTrue("${context.resources.getResourceEntryName(layout)} cuts off \"${t.text}\"", t.paint.measureText(t.text.toString()) <= t.measuredWidth - t.paddingLeft - t.paddingRight + 1)
            }
        }
    }
}
