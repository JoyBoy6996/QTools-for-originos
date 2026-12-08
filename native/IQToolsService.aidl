package com.qtools.originos;
interface IQToolsService {
 String layers() = 0;
 String captureFrameTimes(String packageName) = 1;
 String startMonitoring(String packageName) = 2;
 String monitorSnapshot() = 3;
 String stopMonitoring() = 4;
 String startAutoMonitoring(in String[] gamePackages) = 5;
 String completedSegments(int after, int before) = 6;
 String timeStats(String packageName) = 7;
 String startSystemMonitoring() = 8;
 String recordingStart(int minutes) = 9;
 String recordingStop() = 10;
 String recordingDetail(String id, int from, int until) = 11;
 void acknowledgeRecordingDetail(String id, int until) = 12;
 void destroy() = 16777114;
}
