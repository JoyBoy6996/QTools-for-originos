package com.qtools.originos;
interface IFrameEngineService {
    String heartbeat(String config, boolean interactive);
    void destroy();
}
