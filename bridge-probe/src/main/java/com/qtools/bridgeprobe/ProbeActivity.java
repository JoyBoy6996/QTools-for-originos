package com.qtools.bridgeprobe;

import android.app.Activity;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import moe.shizuku.server.IShizukuService;
import moe.shizuku.server.IRemoteProcess;
import rikka.shizuku.Shizuku;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ProbeActivity extends Activity {
    private TextView result;
    private final AtomicBoolean running = new AtomicBoolean();
    private final Shizuku.OnBinderReceivedListener received = () -> display("Binder received. Request access.");
    private final Shizuku.OnBinderDeadListener dead = () -> display("Binder disconnected.");
    private final Shizuku.OnRequestPermissionResultListener permission = (code, grantResult) ->
        display(grantResult == 0 ? "Permission callback: allowed" : "Permission callback: denied");
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(28, 28, 28, 28);
        result = new TextView(this);
        result.setText("Waiting for Binder from QTools.");
        layout.addView(result);
        button(layout,"Check Binder", () -> display(Shizuku.pingBinder() ? "Binder connected" : "Binder offline"));
        button(layout,"Request permission", () -> {
            try { Shizuku.requestPermission(1); display("Request sent. Return to QTools → App Bridge."); }
            catch (Exception e) { display("Request failed: " + e.getMessage()); }
        });
        button(layout,"Run id", () -> execute(new String[]{"id"}));
        button(layout,"Read SDK version", () -> execute(new String[]{"getprop","ro.build.version.sdk"}));
        button(layout,"Verify unsupported command rejected", () -> execute(new String[]{"sh","-c","echo blocked"}));
        setContentView(layout);
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(permission);
    }
    private void button(LinearLayout parent,String title,Runnable task) {
        Button b=new Button(this);b.setText(title);b.setOnClickListener(v -> task.run());parent.addView(b);
    }
    private void display(String value) { runOnUiThread(() -> { if(!isFinishing() && result!=null)result.setText(value); }); }
    private void execute(String[] command) {
        if(!running.compareAndSet(false,true))return;
        new Thread(() -> {
            try {
                IShizukuService service=IShizukuService.Stub.asInterface(Shizuku.getBinder());
                if(service==null)throw new IllegalStateException("No Binder");
                if(!service.checkSelfPermission())throw new SecurityException("Server authorization missing");
                IRemoteProcess process=service.newProcess(command,null,null);
                try {
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(process.getInputStream())){
                        byte[] buf=new byte[256];int n;
                        while((n=in.read(buf))!=-1){if(bytes.size()+n>4096)throw new IllegalStateException("Output too large");bytes.write(buf,0,n);}
                    }
                    display("Exit "+process.waitFor()+": "+new String(bytes.toByteArray(),StandardCharsets.UTF_8));
                }finally{process.destroy();}
            }catch(Exception e){display("Rejected / failed: "+e.getMessage());}
            finally{running.set(false);}
        },"bridge-probe-test").start();
    }
    @Override protected void onDestroy(){
        Shizuku.removeBinderReceivedListener(received);Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(permission);super.onDestroy();
    }
}
