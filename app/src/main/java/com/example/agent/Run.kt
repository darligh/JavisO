package com.example.agent

import java.util.concurrent.ConcurrentHashMap

/** 현재 실행 중인 작업의 공용 상태 */
object Run {
    @Volatile var cancelled = false
    @Volatile var status = ""
    val approved: MutableSet<String> = ConcurrentHashMap.newKeySet()
}
