package com.qtools.originos;
interface IRamMonitorService {
 String processes() = 0;
 String boost() = 1;
 String scan(String raw) = 2;
 String clean(String raw) = 3;
 void destroy() = 16777114;
}
