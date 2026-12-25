package com.google.android.accessibility.selecttospeak

import com.guang.lab.GuangA11yService

/**
 * 监听服务的「伪装名」组件（上游 v1.13 做法）：
 * 类名照抄系统 SelectToSpeak，让设置页里的无障碍列表看起来像系统自带项；
 * 逻辑全在 GuangA11yService，这里只是个壳，Manifest 里的组件名指向它。
 */
class SelectToSpeakService : GuangA11yService()
