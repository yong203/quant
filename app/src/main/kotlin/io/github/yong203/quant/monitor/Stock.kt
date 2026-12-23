package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import kotlinx.serialization.Serializable

@Serializable
data class Stock(val symbol: String, val name: String, val country: Country)
