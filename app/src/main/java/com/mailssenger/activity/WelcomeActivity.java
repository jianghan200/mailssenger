package com.mailssenger.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;

import com.mailssenger.CommonApplication;
import com.mailssenger.R;

/**
 * Short splash that routes to the inbox or the sign-in screen. The legacy
 * debug menu (with hard-coded accounts) is intentionally gone.
 */
public class WelcomeActivity extends Activity {

    private static final long SPLASH_DELAY_MS = 900L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable route = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) {
                return;
            }
            boolean loggedIn = CommonApplication.getInstance() != null
                    && CommonApplication.getInstance().getRepository().isLoggedIn();
            Class<?> target = loggedIn ? MainActivity.class : LoginActivity.class;
            startActivity(new Intent(WelcomeActivity.this, target));
            overridePendingTransition(R.anim.enter_alpha, R.anim.exit_alpha);
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.welcome);
        handler.postDelayed(route, SPLASH_DELAY_MS);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(route);
        super.onDestroy();
    }
}
