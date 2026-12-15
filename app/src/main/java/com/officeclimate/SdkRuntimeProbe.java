package com.officeclimate;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Checks, inside the running process, that the coroutines ABI the Google Home SDK was
 * compiled against is actually present. Google Home SDK 17.12.0 calls static interface
 * methods (invokestatic on an interface) that only exist in coroutines builds compiled
 * with Kotlin 2.2+ jvm-default semantics (1.11.0+). Coroutines 1.10.2 instead ships
 * Mutex$DefaultImpls / Job$DefaultImpls, so the SDK fails with NoSuchMethodError.
 */
public final class SdkRuntimeProbe {
 private SdkRuntimeProbe() {}

 private static final String[][] REQUIRED = {
  // declaring interface, method name, parameter classes
  {"kotlinx.coroutines.sync.Mutex", "unlock$default", "kotlinx.coroutines.sync.Mutex", "java.lang.Object", "int", "java.lang.Object"},
  {"kotlinx.coroutines.Job", "cancel$default", "kotlinx.coroutines.Job", "java.util.concurrent.CancellationException", "int", "java.lang.Object"},
 };

 /** Returns null when every required method is present, otherwise a precise description. */
 public static String missing() {
  StringBuilder out = new StringBuilder();
  for (String[] r : REQUIRED) {
   try {
    Class<?> owner = Class.forName(r[0]);
    Class<?>[] params = new Class<?>[r.length - 2];
    for (int i = 2; i < r.length; i++) params[i - 2] = type(r[i]);
    Method m = owner.getDeclaredMethod(r[1], params);
    if (!Modifier.isStatic(m.getModifiers())) out.append(r[0]).append('.').append(r[1]).append(" is not static\n");
   } catch (Throwable t) {
    out.append(r[0]).append('.').append(r[1]).append(" missing (").append(t.getClass().getSimpleName()).append(")\n");
   }
  }
  return out.length() == 0 ? null : out.toString().trim();
 }

 public static String summary() {
  String m = missing();
  String old = hasClass("kotlinx.coroutines.sync.Mutex$DefaultImpls") ? "present" : "absent";
  return "Coroutines declared: " + BuildConfig.COROUTINES_DECLARED
   + "\nKotlin stdlib: " + kotlin.KotlinVersion.CURRENT
   + "\nMutex$DefaultImpls (old ABI): " + old
   + "\nSDK coroutine ABI: " + (m == null ? "OK" : "MISSING\n" + m);
 }

 private static boolean hasClass(String name) {
  try { Class.forName(name); return true; } catch (Throwable t) { return false; }
 }

 private static Class<?> type(String name) throws ClassNotFoundException {
  return "int".equals(name) ? int.class : Class.forName(name);
 }
}
