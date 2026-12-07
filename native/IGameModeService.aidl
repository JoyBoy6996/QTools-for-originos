package com.qtools.originos;
interface IGameModeService {
 String inspect(String pkg) = 0;
 String apply(String pkg, String mode, int fps, int scale) = 1;
 String reset(String pkg) = 2;
 void destroy() = 16777114;
}
