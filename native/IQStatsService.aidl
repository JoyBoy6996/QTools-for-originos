package com.qstats.originos;
interface IQStatsService {
 String layers() = 0;
 String captureFrameTimes(String packageName) = 1;
 void destroy() = 16777114;
}
