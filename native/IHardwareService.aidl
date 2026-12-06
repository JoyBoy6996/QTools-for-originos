package com.qtools.originos;
interface IHardwareService {
 String snapshot(String group, boolean skipGpuUsage) = 0;
 void destroy() = 16777114;
}
