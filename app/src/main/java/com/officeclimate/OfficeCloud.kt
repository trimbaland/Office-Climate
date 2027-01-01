package com.officeclimate

import com.google.home.*
import com.google.home.automation.Automation
import com.google.home.matter.MatterTrait
import com.google.home.matter.standard.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Google Home helpers with no Android dependencies, shared by the dashboard and routine screen. */
internal object RuleIdentity {
    const val MARKER="Office Climate disabled lamp-test draft | "
    /** Installation token written into one of our rules, or null when the rule is not ours. */
    fun owner(name:String?,description:String?,prefix:String,rules:List<String>):String? {
        val rule=rules.firstOrNull{name=="$prefix · $it"}?:return null
        val text=description.orEmpty()
        if(!text.startsWith(MARKER))return null
        val token=text.removePrefix(MARKER).substringBefore(" | ")
        return token.takeIf{it.isNotBlank() && text.startsWith("$MARKER$it | $rule | ")}
    }
    /** Reinstalling loses the saved token but not the cloud rules. Re-adopt one unambiguous set. */
    fun adopt(saved:String?,found:Collection<String>):String? =
        if(saved!=null && saved in found) saved else found.distinct().singleOrNull()?:saved
}

internal class Sample<V>(val value:V?,val offline:Boolean)

internal object OfficeTraits {
    suspend fun <T:Any> attempt(ms:Long,block:suspend()->T?):T? = try{withTimeout(ms){block()}}
        catch(_:TimeoutCancellationException){null}
        catch(e:CancellationException){throw e}
        catch(_:Exception){null}
    /** Flow.first() can be the SDK's cached value. forceRead asks the device's source for a
     * new one, delivered through the same flow. Unsupported or slow: keep the cached value. */
    suspend fun <D:Any,V:Any> sample(flow:Flow<D>,force:Boolean,trait:(D)->MatterTrait?,value:(D)->V?):Sample<V>? {
        val before=attempt(7000){flow.first()}?:return null
        var latest=before
        if(force && attempt(5000){trait(before)?.let{it.forceRead();true}}==true)
            latest=attempt(4000){flow.first{value(it)!=value(before)}}?:before
        return Sample(value(latest),trait(latest)?.metadata?.sourceConnectivity?.connectivityState==ConnectivityState.OFFLINE)
    }
}

/** The only place that commands the plug. Only ManualHeat may call switchOn, after its timer is confirmed. */
internal object OfficePlug {
    suspend fun find(structure:Structure):HomeDevice? =
        structure.devices().list().filter{it.name=="Office Heater"&&it.has(OnOffPluginUnitDevice)}.singleOrNull()
    suspend fun home(client:HomeClient):Structure {
        val homes=client.structures().list()
        return homes.singleOrNull()?:homes.filter{find(it)!=null}.singleOrNull()?:error("Could not find one home containing the Office Heater plug")
    }
    suspend fun isOn(plug:HomeDevice):Boolean? =
        OfficeTraits.sample(plug.type(OnOffPluginUnitDevice),true,{it.standardTraits.onOff}){it.standardTraits.onOff?.onOff}?.value
    /** True only after Google Home reports the plug off. */
    suspend fun switchOff(plug:HomeDevice)=switch(plug,false)
    suspend fun switchOn(plug:HomeDevice)=switch(plug,true)
    private suspend fun switch(plug:HomeDevice,on:Boolean):Boolean {
        val flow=plug.type(OnOffPluginUnitDevice)
        val trait=OfficeTraits.attempt(10000){flow.first().standardTraits.onOff}?:return false
        // Always send it: a cached state must not stop the command.
        if(OfficeTraits.attempt(15000){if(on)trait.on() else trait.off();true}!=true)return false
        OfficeTraits.attempt(5000){trait.forceRead();true}
        return OfficeTraits.attempt(15000){flow.first{it.standardTraits.onOff?.onOff==on};true}==true
    }
}

internal object OfficeRules {
    /** The first emission can precede cloud sync, so wait briefly before believing "no rules". */
    suspend fun load(structure:Structure,ours:(Automation)->Boolean):Set<Automation> =
        withTimeoutOrNull(8000){structure.automations().first{all->all.any(ours)}}?:withTimeout(20000){structure.automations().first()}
    /** Pause every listed rule. One failure must not leave the others running; retried once. */
    suspend fun pause(structure:Structure,ids:Set<Id>,changed:()->Unit) {
        if(ids.isEmpty())return
        var failure:Exception?=null
        repeat(2){
            // Automation objects are snapshots: fetch again before each attempt.
            for(rule in withTimeout(20000){structure.automations().first()}.filter{it.id in ids&&it.isActive}){
                try{rule.update{isActive=false};changed()}
                catch(e:CancellationException){throw e}
                catch(e:Exception){failure=e}
            }
            val confirmed=withTimeoutOrNull(20000){structure.automations().first{all->all.none{it.id in ids&&it.isActive}}}
            if(confirmed!=null)return
        }
        throw failure?:IllegalStateException("Google Home did not confirm the rules were paused")
    }
}
