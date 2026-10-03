package com.farescout.mobile;

import android.content.Context;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** Actual WebView/bridge/Keystore smoke tests; no provider or Firebase impersonation. */
@RunWith(AndroidJUnit4.class)
public class NativeFlowTest {
    private String js(ActivityScenario<MainActivity> scenario, String script) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        scenario.onActivity(activity -> {
            try {
                Field field = MainActivity.class.getDeclaredField("webView"); field.setAccessible(true);
                ((WebView)field.get(activity)).evaluateJavascript(script, value -> { result.set(value); done.countDown(); });
            } catch (Exception e) { result.set("ERROR:" + e.getMessage()); done.countDown(); }
        });
        assertTrue("JavaScript callback timed out", done.await(15, TimeUnit.SECONDS));
        return result.get();
    }
    private void ready(ActivityScenario<MainActivity> scenario) throws Exception {
        for (int i=0; i<150; i++) {
            if ("true".equals(js(scenario, "document.readyState === 'complete' && !!window.FareScoutUI && !!document.querySelector('#app > *')"))) return;
            Thread.sleep(100);
        }
        fail("FareScout did not render in the actual Android WebView");
    }
    private void eventually(ActivityScenario<MainActivity> scenario, String script) throws Exception {
        String actual="";
        for(int i=0;i<100;i++) {
            actual=js(scenario,script);
            if("true".equals(actual)) return;
            Thread.sleep(100);
        }
        fail("WebView condition did not settle: " + script + "; last result=" + actual);
    }
    @Test public void onboardingNavigationAndKeystoreSurviveRecreation() throws Exception {
        Context context=ApplicationProvider.getApplicationContext();
        context.getSharedPreferences("farescout_secure",Context.MODE_PRIVATE).edit().clear().commit();
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
            ready(scenario);
            assertEquals("true",js(scenario,"!!document.querySelector('.onboarding .hero-art')"));
            js(scenario,"document.querySelector('[data-action=\"getstarted\"]').click()");
            assertEquals("true",js(scenario,"!!document.querySelector('#authForm')"));
            js(scenario,"document.querySelector('[data-action=\"guest\"]').click()");
            assertEquals("true",js(scenario,"!!document.querySelector('.nav')"));
            js(scenario,"document.querySelector('.nav [data-screen=\"flights\"]').click()");
            assertEquals("true",js(scenario,"!!document.querySelector('#origin') && document.querySelector('#origin').maxLength === -1"));
            js(scenario,"document.querySelector('.nav [data-screen=\"stays\"]').click()");
            assertEquals("true",js(scenario,"document.querySelectorAll('.area img').length === 6"));
            js(scenario,"document.querySelector('.nav [data-screen=\"more\"]').click()");
            String raw=js(scenario,"JSON.parse(FareScoutAndroid.saveIgnavKey('FARESCOUT_NATIVE_TEST_INVALID_KEY')).ok");
            assertEquals("true",raw);
            String stored=context.getSharedPreferences("farescout_secure",Context.MODE_PRIVATE).getString("ignav_key_enc","");
            assertFalse("Key must not be plaintext",stored.contains("FARESCOUT_NATIVE_TEST_INVALID_KEY"));
            assertTrue("Ciphertext and IV must be present",stored.contains("."));
            scenario.recreate(); ready(scenario);
            assertEquals("true",js(scenario,"JSON.parse(FareScoutAndroid.getFlightStatus()).configured"));
            eventually(scenario,"!!document.querySelector('.nav [data-screen=\"home\"].active')");
            js(scenario,"document.querySelector('.nav [data-screen=\"more\"]').click()");
            scenario.onActivity(activity -> activity.getOnBackPressedDispatcher().onBackPressed());
            for(int i=0;i<30;i++){if("true".equals(js(scenario,"!!document.querySelector('.nav [data-screen=\"home\"].active')")))break;Thread.sleep(100);}
            eventually(scenario,"!!document.querySelector('.nav [data-screen=\"home\"].active')");
            js(scenario,"localStorage.clear()");
        } finally { context.getSharedPreferences("farescout_secure",Context.MODE_PRIVATE).edit().clear().commit(); }
    }
}
