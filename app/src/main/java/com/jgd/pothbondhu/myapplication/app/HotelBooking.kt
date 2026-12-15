package com.jgd.pothbondhu.myapplication.app

data class HotelBooking(
    val bookingId: String = "",
    val userId: String = "",
    val userName: String = "",
    val userPhone: String = "",
    val hotelId: String = "",
    val hotelName: String = "",
    val hotelAddress: String = "",
    val hotelPhone: String = "",
    val hotelLat: Double = 0.0,
    val hotelLon: Double = 0.0,
    val checkInDate: String = "",
    val checkOutDate: String = "",
    val guests: Int = 1,
    val rooms: Int = 1,
    val pricePerNight: Double = 0.0,
    val totalPrice: Double = 0.0,
    val specialRequests: String = "",
    val status: String = "Pending",
    val bookingTime: Long = System.currentTimeMillis()
)