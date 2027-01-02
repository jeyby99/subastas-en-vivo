package com.liveauctions.mobile;

import android.os.Bundle;
import android.webkit.WebView;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        getOnBackPressedDispatcher().addCallback(this, new ReturnToPreviousScreen());
    }

    /** Back returns to the previous screen of the web app (GPW-232). Without one, Android leaves the app. */
    private class ReturnToPreviousScreen extends OnBackPressedCallback {

        ReturnToPreviousScreen() {
            super(true);
        }

        @Override
        public void handleOnBackPressed() {
            WebView web = getBridge().getWebView();
            if (web.canGoBack()) {
                web.goBack();
                return;
            }
            setEnabled(false);
            getOnBackPressedDispatcher().onBackPressed();
            setEnabled(true);
        }
    }
}
