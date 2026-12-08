package com.v2ray.ang.handler

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils

/**
 * "Smart Connect": one switch that connects through an automatic group of the configs that belong
 * to the selected subscription.
 *
 * It is built only from what the app already has: a policy group (leastPing balancer with the
 * observatory) whose members are picked by a subscription id and a remarks filter. This class only
 * creates and updates that group and remembers which config to go back to when the switch is off.
 *
 * On a mobile network the filter keeps only the configs whose remarks name the current operator
 * (e.g. "Irancell"); on Wi-Fi, or when the operator is unknown or matches nothing, every config of
 * the subscription is used, so the group can never end up empty.
 */
object SmartConnectManager {
    private const val PREF_ENABLED = "pref_smart_connect_enabled"
    private const val PREF_PREVIOUS_GUID = "pref_smart_connect_previous_guid"
    private const val GROUP_REMARKS = "Smart Connect"
    private const val POLICY_LEAST_PING = "0"

    enum class Result { Enabled, NoSubscription, NotEnoughConfigs, Failed }

    /** Iran mobile operators: MCC+MNC prefix -> case-insensitive regex over config remarks. */
    private val operatorFilters = mapOf(
        "43211" to "(?i)همراه|MCI|Hamrah",
        "43235" to "(?i)ایرانسل|ايرانسل|Irancell|MTN",
        "43220" to "(?i)رایتل|رايتل|Rightel",
    )

    fun isEnabled(): Boolean = MmkvManager.decodeSettingsBool(PREF_ENABLED, false)

    /** Turns Smart Connect on for the subscription of the currently selected config. */
    fun enable(context: Context): Result {
        return try {
            val selectedGuid = MmkvManager.getSelectServer().orEmpty()
            val existingGroup = findGroup()

            // Already pointing at the group: just make sure the flag and the filter are right.
            val baseGuid = if (existingGroup != null && existingGroup.first == selectedGuid) {
                MmkvManager.decodeSettingsString(PREF_PREVIOUS_GUID).orEmpty()
            } else {
                selectedGuid
            }
            val subscriptionId = if (existingGroup != null && existingGroup.first == selectedGuid) {
                existingGroup.second.policyGroupSubscriptionId.orEmpty()
            } else {
                MmkvManager.decodeServerConfig(baseGuid)?.subscriptionId.orEmpty()
            }
            if (subscriptionId.isBlank()) return Result.NoSubscription

            val members = members(subscriptionId)
            if (members.size < 2) return Result.NotEnoughConfigs

            val config = existingGroup?.second ?: ProfileItem.create(EConfigType.POLICYGROUP)
            config.remarks = GROUP_REMARKS
            config.policyGroupType = POLICY_LEAST_PING
            config.policyGroupSubscriptionId = subscriptionId
            config.policyGroupFilter = chooseFilter(context, members)
            config.policyGroupTestOutbounds = true
            config.description = "Auto - ${config.policyGroupFilter.orEmpty()}"

            val groupGuid = MmkvManager.encodeServerConfig(existingGroup?.first.orEmpty(), config)

            if (baseGuid.isNotBlank() && baseGuid != groupGuid) {
                MmkvManager.encodeSettings(PREF_PREVIOUS_GUID, baseGuid)
            }
            MmkvManager.setSelectServer(groupGuid)
            MmkvManager.encodeSettings(PREF_ENABLED, true)
            Result.Enabled
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "SmartConnect: failed to enable", e)
            Result.Failed
        }
    }

    /** Turns Smart Connect off and goes back to the config that was selected before. */
    fun disable() {
        try {
            MmkvManager.encodeSettings(PREF_ENABLED, false)
            val previous = MmkvManager.decodeSettingsString(PREF_PREVIOUS_GUID).orEmpty()
            if (previous.isNotBlank() && MmkvManager.decodeServerConfig(previous) != null) {
                MmkvManager.setSelectServer(previous)
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "SmartConnect: failed to disable", e)
        }
    }

    /** The user picked a config by hand: Smart Connect is no longer in charge. */
    fun onServerSelected(guid: String) {
        if (!isEnabled()) return
        val group = findGroup()
        if (group == null || group.first != guid) {
            MmkvManager.encodeSettings(PREF_ENABLED, false)
        }
    }

    /**
     * Called when the upstream network changed (before the core is reloaded): re-picks the operator
     * filter so the group matches the network the phone is on now.
     */
    fun refreshForNetwork(context: Context) {
        try {
            if (!isEnabled()) return
            val (guid, config) = findGroup() ?: return
            val subscriptionId = config.policyGroupSubscriptionId.orEmpty()
            if (subscriptionId.isBlank()) return
            val members = members(subscriptionId)
            if (members.isEmpty()) return
            val newFilter = chooseFilter(context, members)
            if (newFilter != config.policyGroupFilter.orEmpty()) {
                config.policyGroupFilter = newFilter
                config.description = "Auto - $newFilter"
                MmkvManager.encodeServerConfig(guid, config)
                LogUtil.i(AppConfig.TAG, "SmartConnect: filter updated for the new network")
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "SmartConnect: failed to refresh for network", e)
        }
    }

    private fun findGroup(): Pair<String, ProfileItem>? {
        for (guid in MmkvManager.decodeAllServerList()) {
            val profile = MmkvManager.decodeServerConfig(guid) ?: continue
            if (profile.configType == EConfigType.POLICYGROUP && profile.remarks == GROUP_REMARKS) {
                return guid to profile
            }
        }
        return null
    }

    /** Same eligibility rules the group itself uses, so counts here match the real members. */
    private fun members(subscriptionId: String): List<ProfileItem> {
        return MmkvManager.decodeAllServerList()
            .mapNotNull { MmkvManager.decodeServerConfig(it) }
            .filter { it.subscriptionId == subscriptionId }
            .filter { !it.configType.isComplexType() }
            .filter {
                val server = it.server
                !server.isNullOrEmpty() && (Utils.isPureIpAddress(server) || Utils.isValidUrl(server))
            }
    }

    /** The operator filter for the current network, or "" (all configs) when it can't be used. */
    private fun chooseFilter(context: Context, members: List<ProfileItem>): String {
        val filter = currentOperatorFilter(context) ?: return ""
        val matches = members.count {
            try {
                Regex(filter).containsMatchIn(it.remarks)
            } catch (_: Exception) {
                false
            }
        }
        return if (matches > 0) filter else ""
    }

    @Suppress("DEPRECATION")
    private fun currentOperatorFilter(context: Context): String? {
        return try {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            var cellular = false
            for (network in connectivity.allNetworks) {
                val caps = connectivity.getNetworkCapabilities(network) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) {
                    return null
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) cellular = true
            }
            if (!cellular) return null
            val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                ?: return null
            val operator = telephony.networkOperator.orEmpty()
            operatorFilters.entries.firstOrNull { operator.startsWith(it.key) }?.value
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "SmartConnect: could not read the network operator", e)
            null
        }
    }
}
