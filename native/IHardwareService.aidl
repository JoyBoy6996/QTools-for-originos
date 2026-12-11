package com.qtools.originos;
interface IHardwareService {
 String snapshot(String group, boolean skipGpuUsage) = 0;
 String snapshotBatch(in String[] groups) = 1;
 void destroy() = 16777114;
}
