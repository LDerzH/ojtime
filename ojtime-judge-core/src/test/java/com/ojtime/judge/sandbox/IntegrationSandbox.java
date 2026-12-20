package com.ojtime.judge.sandbox;

import com.ojtime.judge.checker.DiffChecker;

final class IntegrationSandbox {
    private IntegrationSandbox() {}

    // 判题、自测、检查器预编译三个区域都偏移 180 个槽位，单个槽位占 4 个 isolate box。
    static IsolateSandbox create() {
        return new IsolateSandbox(new DiffChecker(), 180);
    }
}
