package com.smartledger.app;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;
import com.smartledger.app.autorecord.AutoRecordPlugin;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(AutoRecordPlugin.class);
        registerPlugin(BiometricPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
