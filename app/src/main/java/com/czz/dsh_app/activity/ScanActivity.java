package com.czz.dsh_app.activity;

import android.content.Intent;
import android.os.Bundle;

import com.czz.dsh_app.R;
import com.google.zxing.Result;
import com.king.camera.scan.AnalyzeResult;
import com.king.camera.scan.CameraScan;
import com.king.zxing.BarcodeCameraScanActivity;

/**
 * 扫码页：用 zxing-lite 的相机扫描，扫到第一个码就停止相机并回传文本。
 */
public final class ScanActivity extends BarcodeCameraScanActivity {

    @Override
    public int getLayoutId() {
        return R.layout.activity_scan;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        findViewById(R.id.btn_scan_back).setOnClickListener(v -> finish());
    }

    @Override
    public void initCameraScan(CameraScan<Result> cameraScan) {
        super.initCameraScan(cameraScan);
        cameraScan.setPlayBeep(false).setVibrate(false);
    }

    @Override
    public void onScanResultCallback(AnalyzeResult<Result> result) {
        getCameraScan().stopCamera();
        Intent data = new Intent()
                .putExtra(CameraScan.SCAN_RESULT, result.getResult().getText());
        setResult(RESULT_OK, data);
        finish();
    }
}
