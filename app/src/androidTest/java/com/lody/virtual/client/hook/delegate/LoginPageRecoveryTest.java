package com.lody.virtual.client.hook.delegate;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import androidx.activity.ComponentActivity;
import androidx.test.core.app.ActivityScenario;
import org.junit.Test;
import static org.junit.Assert.*;

/** Entirely local web content, no account, provider login, or network traffic. */
public final class LoginPageRecoveryTest {
    private static Button retry(View node) {
        if (node instanceof Button) return (Button)node;
        if (node instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)node;
            for(int i=0;i<group.getChildCount();i++) {
                Button result=retry(group.getChildAt(i));
                if (result!=null) return result;
            }
        }
        return null;
    }
    @Test public void onlyTheCurrentBlankViewOffersRetryAndRenderedContentRetiresIt() {
        try (ActivityScenario<ComponentActivity> scenario=ActivityScenario.launch(ComponentActivity.class)) {
            MicrogLoginPage[] page=new MicrogLoginPage[1];
            WebView[] contents=new WebView[1];
            scenario.onActivity(a->{
                a.setContentView(new android.widget.FrameLayout(a));
                page[0]=new MicrogLoginPage(a);
                page[0].start();
                WebView web=new WebView(a);
                contents[0]=web;
                web.setVisibility(View.INVISIBLE);
                web.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ONLY);
                web.getSettings().setBlockNetworkLoads(true);
                a.setContentView(web);
            });
            // Stay on the provider's welcome page longer than the original
            // watchdog lasted. A late reveal must start a fresh visible wait.
            SystemClock.sleep(40000);
            scenario.onActivity(a->{
                assertNull(retry(a.findViewById(android.R.id.content)));
                contents[0].setVisibility(View.VISIBLE);
            });
            SystemClock.sleep(2000);
            scenario.onActivity(a->assertNull(retry(a.findViewById(android.R.id.content))));
            boolean[] prompted={false};
            long until=SystemClock.elapsedRealtime()+24000;
            while (!prompted[0] && SystemClock.elapsedRealtime()<until) {
                SystemClock.sleep(350);
                scenario.onActivity(a->prompted[0]=retry(a.findViewById(android.R.id.content))!=null);
            }
            scenario.onActivity(a->{
                WebView web=contents[0];
                assertFalse(web.getSettings().getBlockNetworkLoads());
                assertEquals(WebSettings.LOAD_DEFAULT,web.getSettings().getCacheMode());
                assertTrue("Missing blank page retry. shown="+web.isShown()+" focus="+a.hasWindowFocus()+
                        " height="+web.getContentHeight()+" loading="+web.getProgress()+" history="+web.canGoBack(),prompted[0]);
                Button button=retry(a.findViewById(android.R.id.content));
                assertNotNull(button);
                button.performClick();
                assertNull(retry(a.findViewById(android.R.id.content)));
                web.loadData("<html><body><p>local form</p></body></html>","text/html","utf-8");
            });
            SystemClock.sleep(2000);
            scenario.onActivity(a->{
                assertTrue(contents[0].getContentHeight()>0);
                assertNull(retry(a.findViewById(android.R.id.content)));
                page[0].close();
                a.setContentView(new android.widget.FrameLayout(a));
                contents[0].destroy();
            });
        }
    }
}
