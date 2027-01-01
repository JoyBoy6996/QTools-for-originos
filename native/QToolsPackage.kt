package com.qtools.originos
import com.facebook.react.ReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.uimanager.ViewManager
class QToolsPackage : ReactPackage {
 override fun createNativeModules(context: ReactApplicationContext): List<NativeModule> = listOf(QToolsModule(context),CloudShareModule(context),DiagnosticsModule(context),QToolsUtilities(context),NetworkLockModule(context),RefreshRateModule(context),GameModeModule(context),RamMonitorModule(context),CpuAppsModule(context),ApkEditorModule(context),ApkSetModule(context),FileManagerModule(context),BatteryMonitorModule(context),FrameEngineModule(context),TweaksModule(context),CoreSyncModule(context),AppCompilerModule(context),AppFontsModule(context),WirelessAdbModule(context),OriginPlayerLabModule(context))
 override fun createViewManagers(context: ReactApplicationContext): List<ViewManager<*, *>> = emptyList()
}

