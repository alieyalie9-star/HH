package com.dualnet.downloader.engine

import com.dualnet.downloader.model.TransportType
import kotlin.math.floor

/**
 * Distributes the user's connection budget over the active transports.
 *
 * Dynamic mode uses measured throughput: a transport measured at 8 MB/s receives roughly four
 * times the connections of one measured at 2 MB/s, while each active transport always keeps at
 * least one connection so it can keep contributing and its speed stays measurable.
 */
class AdaptiveAllocator {

    fun dynamicDistribution(
        active: Set<TransportType>,
        speeds: Map<TransportType, Double>,
        totalConnections: Int,
    ): Map<TransportType, Int> {
        if (active.isEmpty()) return emptyMap()
        val budget = totalConnections.coerceAtLeast(active.size)
        val ordered = active.sortedBy { it.ordinal }
        if (ordered.size == 1) return mapOf(ordered.first() to budget)

        val base = ordered.associateWith { 1 }.toMutableMap()
        val measured = ordered.filter { (speeds[it] ?: 0.0) > 1.0 }
        if (measured.isEmpty()) {
            // No measurements yet: spread evenly.
            var remaining = budget - ordered.size
            var index = 0
            while (remaining > 0) {
                val type = ordered[index % ordered.size]
                base[type] = base.getValue(type) + 1
                remaining--
                index++
            }
            return base
        }

        val sum = measured.sumOf { speeds[it] ?: 0.0 }
        val shares = measured.associateWith { budget * ((speeds[it] ?: 0.0) / sum) }
        val fractions = ArrayList<Pair<TransportType, Double>>()
        for ((type, share) in shares) {
            // Each active transport keeps at least one connection so it stays measurable.
            val whole = floor(share).toInt().coerceAtLeast(1)
            base[type] = whole
            fractions.add(type to (share - floor(share)))
        }
        var assigned = base.values.sum()
        fractions.sortByDescending { it.second }
        var index = 0
        while (assigned < budget) {
            val type = fractions[index % fractions.size].first
            base[type] = base.getValue(type) + 1
            assigned++
            index++
        }
        // Trim excess connections from the least deserving transports while keeping one each.
        while (assigned > budget) {
            val type = base.filterValues { it > 1 }.minByOrNull { it.value }?.key ?: break
            base[type] = base.getValue(type) - 1
            assigned--
        }
        return base
    }

    /**
     * Manual mode: the user's Wi-Fi share is honoured and remaining connections go to cellular.
     * When only one transport is active it receives the whole budget.
     */
    fun manualDistribution(
        active: Set<TransportType>,
        shares: Map<TransportType, Int>,
        totalConnections: Int,
    ): Map<TransportType, Int> {
        if (active.isEmpty()) return emptyMap()
        val budget = totalConnections.coerceAtLeast(active.size)
        if (active.size == 1) return mapOf(active.first() to budget)
        val requested = active.associateWith { (shares[it] ?: 0).coerceAtLeast(1) }
        val sum = requested.values.sum()
        val result = HashMap<TransportType, Int>()
        var assigned = 0
        for ((type, count) in requested) {
            val scaled = if (sum == 0) 1 else (count.toDouble() / sum * budget).toInt().coerceAtLeast(1)
            result[type] = scaled
            assigned += scaled
        }
        // Fix rounding so the total matches the budget exactly.
        while (assigned < budget) {
            for (type in active.sortedBy { it.ordinal }) {
                if (assigned >= budget) break
                result[type] = result.getValue(type) + 1
                assigned++
            }
        }
        while (assigned > budget) {
            val type = result.maxByOrNull { it.value }?.key ?: break
            if (result.getValue(type) <= 1) break
            result[type] = result.getValue(type) - 1
            assigned--
        }
        return result
    }
}
