package com.qtools.originos
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
internal val LocalWatch = compositionLocalOf { false }
internal val LocalAmoledTheme = compositionLocalOf { false }
@Composable internal fun watchTopAppBarInsets(): WindowInsets = WindowInsets(0,0,0,0)
@Composable internal fun ColumnScope.CenteredMessage(content:@Composable ()->Unit) {
    Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp),contentAlignment=Alignment.Center){content()}
}
class FileManagerActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  PrivilegedFiles.initialize(applicationContext)
  setContent {
   val scheme=if(isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
   MaterialTheme(colorScheme=scheme){
    Surface(Modifier.fillMaxSize()){
     Column(Modifier.fillMaxSize().systemBarsPadding()){
      FilesScreen(16.dp){finish()}
     }
    }
   }
  }
 }
}
