package com.officeclimate;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class HomeLaunchTest {
 @Test public void nativeScreenCanOpenWithoutConsent(){
  try(ActivityScenario<HomeConnectionActivity> scenario=ActivityScenario.launch(HomeConnectionActivity.class)){
   scenario.onActivity(a->{assertNotNull(a.findViewById(android.R.id.content));assertFalse(a.isFinishing());});
   android.os.SystemClock.sleep(3000);
   scenario.onActivity(a->assertFalse(a.isFinishing()));
  }
 }
}
