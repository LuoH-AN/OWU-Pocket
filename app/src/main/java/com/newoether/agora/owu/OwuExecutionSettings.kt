package com.newoether.agora.owu

import kotlinx.serialization.Serializable

@Serializable
data class OwuExecutionSettings(val machineId: String = "", val directory: String = "", val toolIds: List<String>? = null)
