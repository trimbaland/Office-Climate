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
}
