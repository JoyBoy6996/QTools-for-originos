package com.qstats.originos;
interface IQStatsService {
 String layers() = 0;
 String captureFrameTimes(String packageName) = 1;
 String startMonitoring(String packageName) = 2;
 String monitorSnapshot() = 3;
 String stopMonitoring() = 4;
 void destroy() = 16777114;
}
