package com.qtools.originos
import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

internal val LocalWatch = compositionLocalOf { false }
internal val LocalAmoledTheme = compositionLocalOf { false }
internal val LocalFileTheme = compositionLocalOf { FileThemeSpec.fallback() }
internal val FileCardShape = RoundedCornerShape(28.dp)
internal val FileActionShape = CircleShape

@Composable internal fun fileTap():()->Unit{
    val view=LocalView.current
    val enabled=LocalFileTheme.current.haptics
    return { if(enabled) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Unit }
}
@Composable internal fun watchTopAppBarInsets(): WindowInsets = WindowInsets(0,0,0,0)
@Composable internal fun ColumnScope.CenteredMessage(content:@Composable ()->Unit) {
    Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp),contentAlignment=Alignment.Center){content()}
}
private fun FilePalette.color(key:String)=Color(android.graphics.Color.parseColor(this[key]))
private fun FilePalette.scheme():ColorScheme {
    val base=if(light)lightColorScheme() else darkColorScheme()
    return base.copy(
        primary=color("accent"),onPrimary=color("onAccent"),
        primaryContainer=color("raised"),onPrimaryContainer=color("ink"),
        secondary=color("accent"),onSecondary=color("onAccent"),
        secondaryContainer=color("raised"),onSecondaryContainer=color("ink"),
        tertiary=color("accent"),onTertiary=color("onAccent"),
        background=color("bg"),onBackground=color("ink"),surface=color("surface"),
        onSurface=color("ink"),surfaceVariant=color("raised"),onSurfaceVariant=color("muted"),
        surfaceTint=Color.Transparent,outline=color("line"),outlineVariant=color("line"),
        error=color("danger"),onError=color("bg"),errorContainer=color("raised"),onErrorContainer=color("danger"),
        surfaceBright=color("raised"),surfaceDim=color("bg"),surfaceContainerLowest=color("bg"),
        surfaceContainerLow=color("surface"),surfaceContainer=color("surface"),
        surfaceContainerHigh=color("surface"),surfaceContainerHighest=color("raised")
    )
}
private val fileTypography=Typography(
    bodyLarge=TextStyle(fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.Normal),
    bodyMedium=TextStyle(fontSize=13.sp,lineHeight=18.sp),
    bodySmall=TextStyle(fontSize=12.sp,lineHeight=17.sp),
    titleLarge=TextStyle(fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.SemiBold),
    titleMedium=TextStyle(fontSize=18.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold),
    titleSmall=TextStyle(fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.Medium),
    labelLarge=TextStyle(fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold),
    labelMedium=TextStyle(fontSize=12.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium)
)
/** Match the selected app face while retaining every existing Material text size and weight. */
private fun fileTypography(family:FontFamily?):Typography{
    if(family==null)return fileTypography
    fun TextStyle.withFace()=copy(fontFamily=family)
    return fileTypography.copy(
        displayLarge=fileTypography.displayLarge.withFace(),displayMedium=fileTypography.displayMedium.withFace(),displaySmall=fileTypography.displaySmall.withFace(),
        headlineLarge=fileTypography.headlineLarge.withFace(),headlineMedium=fileTypography.headlineMedium.withFace(),headlineSmall=fileTypography.headlineSmall.withFace(),
        titleLarge=fileTypography.titleLarge.withFace(),titleMedium=fileTypography.titleMedium.withFace(),titleSmall=fileTypography.titleSmall.withFace(),
        bodyLarge=fileTypography.bodyLarge.withFace(),bodyMedium=fileTypography.bodyMedium.withFace(),bodySmall=fileTypography.bodySmall.withFace(),
        labelLarge=fileTypography.labelLarge.withFace(),labelMedium=fileTypography.labelMedium.withFace(),labelSmall=fileTypography.labelSmall.withFace()
    )
}
class FileManagerActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  PrivilegedFiles.initialize(applicationContext)
  val spec=runCatching{FileThemeSpec.parse(intent.getStringExtra(FileThemeSpec.EXTRA).orEmpty())}.getOrElse{FileThemeSpec.fallback()}
  WindowCompat.setDecorFitsSystemWindows(window,false)
  val selectedFamily=runCatching{AppFontStore.typeface(this,AppFontStore.restore(this))?.let{FontFamily(it)}}.getOrNull()
  val typography=fileTypography(selectedFamily)
  setContent {
   val palette=spec.resolve(!isSystemInDarkTheme())
   val scheme=remember(palette){palette.scheme()}
   SideEffect {
       window.statusBarColor=scheme.background.toArgb()
       window.navigationBarColor=scheme.background.toArgb()
       WindowCompat.getInsetsController(window,window.decorView).apply{
           isAppearanceLightStatusBars=palette.light
           isAppearanceLightNavigationBars=palette.light
       }
   }
   CompositionLocalProvider(LocalFileTheme provides spec, LocalAmoledTheme provides (palette["bg"]=="#000000")){
    MaterialTheme(colorScheme=scheme,typography=typography,
        shapes=Shapes(extraSmall=FileActionShape,small=FileActionShape,medium=FileCardShape,large=FileCardShape,extraLarge=FileCardShape)){
     Surface(Modifier.fillMaxSize(),color=scheme.background){
      Column(Modifier.fillMaxSize().systemBarsPadding()){
       if(intent.getBooleanExtra("qtools.downloadFolder",false))FilesScreen(16.dp,"/storage/emulated/0/Download/QTools"){finish()} else FilesScreen(16.dp){finish()}
      }
     }
    }
   }
  }
 }
}
