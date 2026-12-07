package com.qtools.originos;
interface IShellService {
 String identity() = 0;
 String start(String command) = 1;
 String read(String id, long after) = 2;
 void cancel(String id) = 3;
 void destroy() = 16777114;
}
