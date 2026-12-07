package com.qtools.originos;
interface IDaemonActivationService {
 String launch(in byte[] key) = 0;
 String stopAllDaemons() = 1;
 void destroy() = 16777114;
}
