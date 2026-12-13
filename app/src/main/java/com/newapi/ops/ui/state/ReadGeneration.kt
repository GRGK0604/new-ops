package com.newapi.ops.ui.state

/**
 * 详情页的读代次：每次发起整对象读取拿一个代次，结果只在代次仍是最新时回填。
 * 开始或完成一次修改操作时调用 [invalidate]，让期间在途的旧读作废，操作结果优先；
 * 服务端已经改过之后，修改前发出的读不能再把旧值画回来。只在一个线程（主线程）上使用。
 */
class ReadGeneration {
    private var current = 0L

    fun startRead(): Long = ++current

    fun invalidate() {
        current++
    }

    fun isCurrent(token: Long): Boolean = token == current
}
