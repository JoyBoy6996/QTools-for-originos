package com.qtools.originos;
interface IAppCompilerService {
 String capabilities() = 0;
 String inspect(String pkg) = 1;
 String start(String id, String pkg, String mode) = 2;
 String poll(String id) = 3;
 String cancel(String id) = 4;
 void destroy() = 16777114;
}
