package com.qtools.originos;
interface IDaemonActivationService {
 String launch(in byte[] key) = 0;
 void destroy() = 16777114;
}
