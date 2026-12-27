package com.nuvio.tv.settings.sharing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Settings were being written while they were read: reading them again a moment later works. */
internal class SettingsBusyException(message:String):IllegalStateException(message)

/** Multi-owner copies cannot be exported halfway through or race a restore. */
internal object SharingTransactions {
 private val epoch=MutableStateFlow(0L)
 fun begin():Long {
  val current=epoch.value
  check(current%2L==0L && epoch.compareAndSet(current,current+1)) { "Settings are being restored or copied. Try again." }
  return current+1
 }
 fun finish(token:Long) {check(epoch.compareAndSet(token,token+1))}
 fun snapshot():Long=epoch.value.also {if(it%2L!=0L) throw SettingsBusyException("Settings are being copied. Sync will retry.")}
 fun verify(token:Long) {if(epoch.value!=token) throw SettingsBusyException("Settings changed while preparing sync. Sync will retry.")}

 /** Runs [read], waiting for a restore or copy to finish first and reading again when one got in between. Gives up after [tries]. */
 suspend fun <T> whenQuiet(tries:Int=5,waitMs:Long=10_000,read:suspend ()->T):T {
  repeat(tries-1) {
   withTimeoutOrNull(waitMs) {epoch.first {it%2L==0L}}
   try {return read()} catch(_:SettingsBusyException) {}
  }
  return read()
 }
}
