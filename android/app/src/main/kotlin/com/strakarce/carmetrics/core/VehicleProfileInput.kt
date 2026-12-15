package com.strakarce.carmetrics.core

data class VehicleProfileInput(val name: String, val kind: String) {
    companion object {
        fun validated(name: String?, kind: String?): VehicleProfileInput {
            val normalizedName = name?.trim().orEmpty()
            require(normalizedName.isNotEmpty() && normalizedName.length <= 80) {
                "Vehicle name must contain 1 to 80 characters."
            }
            require(kind == "car" || kind == "motorcycle") {
                "Vehicle kind must be car or motorcycle."
            }
            return VehicleProfileInput(normalizedName, kind)
        }
    }
}
