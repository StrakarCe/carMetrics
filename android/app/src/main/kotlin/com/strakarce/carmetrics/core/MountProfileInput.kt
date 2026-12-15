package com.strakarce.carmetrics.core

data class MountProfileInput(
    val name: String,
    val vehicleId: String,
    val phoneToVehicle: Quaternion,
) {
    companion object {
        fun validated(name: String?, vehicleId: String?, quaternion: List<Double>?): MountProfileInput {
            val normalizedName = name?.trim().orEmpty()
            require(normalizedName.isNotEmpty() && normalizedName.length <= 80) {
                "Mount name must contain 1 to 80 characters."
            }
            require(!vehicleId.isNullOrBlank()) { "A vehicle is required for a mount." }
            require(quaternion != null && quaternion.size == 4 && quaternion.all { it.isFinite() }) {
                "The mount orientation requires four finite quaternion components."
            }
            val rotation = Quaternion(quaternion[0], quaternion[1], quaternion[2], quaternion[3]).normalized()
            return MountProfileInput(normalizedName, vehicleId, rotation)
        }
    }
}
