package org.netpractice.app

import kotlin.random.Random

fun main() {
    val modes = CaptureStability.choices(30,false,true,true)
    check(modes == listOf(CaptureStability.PREVIEW, CaptureStability.OPTICAL, CaptureStability.DEFAULT))
    check(CaptureStability.choices(30,false,false,true).first()==CaptureStability.OPTICAL)
    check(CaptureStability.choices(60,false,true,true).first()==CaptureStability.OPTICAL)
    check(CaptureStability.choices(60,false,true,false).first()==CaptureStability.PREVIEW)
    check(CaptureStability.choices(120,true,true,true)==listOf(CaptureStability.OPTICAL,CaptureStability.DEFAULT))
    check(CaptureStability.choices(30,false,false,false).single()==CaptureStability.DEFAULT)

    val guard = DeliveryProtection()
    check(!guard.active(10,false) && guard.active(10,true))
    guard.protect(100)
    check(guard.active(4599,false))
    guard.protect(4500)
    check(guard.active(8999,false) && !guard.active(9000,false) && guard.active(9900,true))

    val check = MountCheck()
    var t = 0L
    val rng = Random(100)
    val w = MountCheck.WIDTH
    val h = MountCheck.HEIGHT
    val original = IntArray(w*h){rng.nextInt(30,185)*0x010101}
    fun frame(dx:Int, dy:Int, gain:Int=0)=IntArray(w*h) {
        original[((it/w+dy+h)%h)*w + (it%w+dx+w)%w] + gain*0x010101
    }
    fun moved(frame:IntArray,delay:Long=400):Boolean {
        t+=delay
        return check.shifted(frame,t)
    }
    check(!moved(original))
    repeat(120){ check(!moved(frame(rng.nextInt(-2,3),rng.nextInt(-3,4),rng.nextInt(-20,20)))) }
    repeat(18){check(!moved(frame(2,-3)))}
    // Slight roll around the frame centre and a brightness change.
    val roll = IntArray(w*h) {
        val x = it % w
        val y = it / w
        val sx = (x + (y - h/2)*.024f + .5f).toInt().coerceIn(0,w-1)
        val sy = (y - (x - w/2)*.024f + .5f).toInt().coerceIn(0,h-1)
        original[sy*w+sx] + 0x080808
    }
    repeat(12){check(!moved(roll))}
    repeat(7){check(!moved(frame(8,5)))}
    check(!moved(original))
    repeat(14){check(!moved(IntArray(w*h)))}
    repeat(20){check(!moved(frame(6+it%9*3,7)))}
    val remount=frame(9,7)
    check.interrupt()
    repeat(7){check(!moved(remount))}
    check(!moved(remount,2100))
    repeat(7){check(!moved(remount))}
    check(moved(remount))
    check.reset()
    repeat(10){check(!moved(remount))}
    // Use the same adaptive schedule as the preview. Short shakes and a
    // half-second pan must not invalidate the guide, including at high FPS.
    fun sample(f: IntArray) = moved(f, check.intervalMs)
    check.reset()
    check(!sample(original))
    val idleDelay = check.intervalMs
    repeat(6) { check(!sample(remount)) }
    check(check.settling && check.intervalMs < idleDelay)
    check(!sample(original) && !check.settling)
    repeat(6) { check(!sample(remount)) }
    check.interrupt()
    check(!check.settling)
    val start = t
    repeat(8) { check(!sample(remount)) }
    check(sample(remount) && t-start in 650..1000)
    check.reset()
    check(!sample(original))
    repeat(8) { check(!sample(remount)) }
    check(!moved(remount, 650))
    check(!sample(remount))
    println("PASS: stabilization preferences, jitter, lighting, brief pans, obstruction, dropped frames and sustained relocation")
}
