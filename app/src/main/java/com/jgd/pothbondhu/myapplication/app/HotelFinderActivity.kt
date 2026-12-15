package com.jgd.pothbondhu.myapplication.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.DecimalFormat

class HotelFinderActivity : AppCompatActivity() {

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var recyclerView: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var sortSpinner: Spinner
    private lateinit var filterButton: Button
    private lateinit var noResultsText: TextView

    private var currentLatitude: Double = 23.8103
    private var currentLongitude: Double = 90.4125
    private var hotelsList = mutableListOf<Hotel>()
    private lateinit var hotelAdapter: HotelAdapter

    private val LOCATION_PERMISSION_REQUEST = 100
    private val SEARCH_RADIUS_METERS = 5000

    // UI-thread scope, cancelled in onDestroy so nothing leaks
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hotel_finder)

        setupViews()
        setupToolbar()
        requestLocationPermission()
        setupSortSpinner()
    }

    private fun setupViews() {
        recyclerView = findViewById(R.id.hotelRecyclerView)
        progressBar = findViewById(R.id.progressBar)
        sortSpinner = findViewById(R.id.sortSpinner)
        filterButton = findViewById(R.id.filterButton)
        noResultsText = findViewById(R.id.noResultsText)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        hotelAdapter = HotelAdapter { hotel ->
            showHotelDetails(hotel)
        }

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = hotelAdapter
    }

    private fun setupToolbar() {
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Find Hotels Nearby"
    }

    private fun setupSortSpinner() {
        val sortOptions = arrayOf(
            "⭐ Sort by Rating (Highest First)",
            "💰 Sort by Price (Lowest First)",
            "📏 Sort by Distance (Nearest First)"
        )
        val arrayAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, sortOptions)
        arrayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        sortSpinner.adapter = arrayAdapter

        sortSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                if (hotelsList.isNotEmpty()) sortHotels(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>) {}
        }

        filterButton.setOnClickListener { searchHotels() }
    }

    private fun requestLocationPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED) {
            getCurrentLocation()
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
                LOCATION_PERMISSION_REQUEST
            )
        }
    }

    private fun getCurrentLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) {
            searchHotels(); return
        }

        progressBar.visibility = View.VISIBLE

        fusedLocationClient.lastLocation.addOnSuccessListener { location ->
            if (location != null) {
                currentLatitude = location.latitude
                currentLongitude = location.longitude
                searchHotels()
            } else {
                progressBar.visibility = View.GONE
                Toast.makeText(this, "Could not get location. Using default location.", Toast.LENGTH_SHORT).show()
                searchHotels()
            }
        }.addOnFailureListener {
            progressBar.visibility = View.GONE
            searchHotels()
        }
    }

    private fun searchHotels() {
        progressBar.visibility = View.VISIBLE
        noResultsText.visibility = View.GONE

        // Capture the search point now, so it cannot change while the request runs
        val lat = currentLatitude
        val lon = currentLongitude

        scope.launch {
            try {
                val hotels = withContext(Dispatchers.IO) {
                    try {
                        parseHotels(OverpassClient.query(buildHotelQuery(lat, lon)), lat, lon)
                    } catch (e: Exception) {
                        // Public Overpass servers are often down or overloaded; Photon uses the same OSM data
                        android.util.Log.w("HotelFinder", "Overpass failed, using Photon: ${e.message}")
                        searchPhoton(lat, lon)
                    }
                }

                progressBar.visibility = View.GONE
                hotelsList.clear()
                hotelsList.addAll(hotels)

                if (hotelsList.isNotEmpty()) {
                    sortHotels(sortSpinner.selectedItemPosition)
                    recyclerView.visibility = View.VISIBLE
                    noResultsText.visibility = View.GONE
                } else {
                    hotelAdapter.updateHotels(hotelsList)
                    recyclerView.visibility = View.GONE
                    noResultsText.visibility = View.VISIBLE
                }
            } catch (e: Exception) {
                progressBar.visibility = View.GONE
                Toast.makeText(
                    this@HotelFinderActivity,
                    "❌ ${e.message ?: "Hotel search failed"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * `out center` gives tags for every element and a center point for ways
     * (hotel buildings). The old query used `out body; >; out skel qt;`, which
     * returned ways without a center, so every hotel mapped as a building was skipped.
     */
    private fun buildHotelQuery(lat: Double, lon: Double): String {
        val around = "(around:$SEARCH_RADIUS_METERS,$lat,$lon)"
        return """
            [out:json][timeout:25];
            (
              node["tourism"="hotel"]$around;
              way["tourism"="hotel"]$around;
              node["tourism"="guest_house"]$around;
              way["tourism"="guest_house"]$around;
            );
            out center 80;
        """.trimIndent()
    }

    private fun parseHotels(responseBody: String, userLat: Double, userLon: Double): List<Hotel> {
        val hotels = mutableListOf<Hotel>()
        val seenIds = HashSet<Long>()
        val elements = JSONObject(responseBody).optJSONArray("elements") ?: return emptyList()

        for (i in 0 until elements.length()) {
            val element = elements.getJSONObject(i)

            val lat: Double
            val lon: Double
            when (element.optString("type")) {
                "node" -> {
                    lat = element.getDouble("lat")
                    lon = element.getDouble("lon")
                }
                "way" -> {
                    val center = element.optJSONObject("center") ?: continue
                    lat = center.getDouble("lat")
                    lon = center.getDouble("lon")
                }
                else -> continue
            }

            val id = element.getLong("id")
            if (!seenIds.add(id)) continue

            val tags = element.optJSONObject("tags") ?: continue

            // optString returns "" (never null) for a missing tag, so check for blank
            val name = tags.optString("name").takeIf { it.isNotBlank() } ?: continue

            val distance = calculateDistance(userLat, userLon, lat, lon)

            var rating = tags.optString("rating").toDoubleOrNull() ?: 0.0
            if (rating == 0.0) rating = tags.optString("stars").toDoubleOrNull() ?: 0.0

            val priceStr = tags.optString("price").ifBlank { tags.optString("charge") }
            val pricePerNight = if (priceStr.isNotBlank())
                priceStr.replace("[^\\d.]".toRegex(), "").toDoubleOrNull() ?: 0.0
            else 0.0

            val phone = tags.optString("phone").ifBlank { tags.optString("contact:phone") }

            val addressParts = listOf(
                tags.optString("addr:housenumber"),
                tags.optString("addr:street"),
                tags.optString("addr:suburb"),
                tags.optString("addr:city")
            ).filter { it.isNotBlank() }
            val address = if (addressParts.isNotEmpty()) addressParts.joinToString(", ")
            else "Near your location"

            fun has(key: String) = tags.has(key) && tags.optString(key) != "no"

            val amenities = mutableListOf<String>()
            if (has("wifi") || has("internet_access")) amenities.add("WiFi")
            if (has("air_conditioning")) amenities.add("AC")
            if (has("breakfast")) amenities.add("Breakfast")
            if (has("parking")) amenities.add("Parking")
            if (tags.has("restaurant")) amenities.add("Restaurant")

            hotels.add(
                Hotel(
                    id = id.toString(),
                    name = name,
                    address = address,
                    latitude = lat,
                    longitude = lon,
                    rating = rating,
                    pricePerNight = pricePerNight,
                    phone = phone,
                    amenities = amenities,
                    distance = distance,
                    // OpenStreetMap has no review counts. The old code invented a random
                    // number, which showed users fake reviews, so it is 0 now.
                    reviewCount = 0
                )
            )
        }

        return hotels.sortedBy { it.distance }.take(60)
    }

    /** Fallback search. Photon has no phone, price or amenity data, only name, address and location. */
    private suspend fun searchPhoton(userLat: Double, userLon: Double): List<Hotel> {
        val json = OverpassClient.get(
            "https://photon.komoot.io/api/?q=hotel&lat=$userLat&lon=$userLon&limit=50&osm_tag=tourism:hotel"
        )
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        val hotels = mutableListOf<Hotel>()
        for (i in 0 until features.length()) {
            val f = features.getJSONObject(i)
            val p = f.optJSONObject("properties") ?: continue
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val name = p.optString("name").takeIf { it.isNotBlank() } ?: continue
            val lon = coords.getDouble(0)
            val lat = coords.getDouble(1)
            val distance = calculateDistance(userLat, userLon, lat, lon)
            // Photon only biases by location, so drop results from other cities
            if (distance > SEARCH_RADIUS_METERS * 4) continue
            val address = listOf("housenumber", "street", "district", "city")
                .map { p.optString(it) }.filter { it.isNotBlank() }
                .joinToString(", ").ifBlank { "Near your location" }
            hotels.add(
                Hotel(
                    id = p.optString("osm_id", "$lat,$lon"), name = name, address = address,
                    latitude = lat, longitude = lon, rating = 0.0, pricePerNight = 0.0,
                    phone = "", amenities = emptyList(), distance = distance, reviewCount = 0
                )
            )
        }
        return hotels.sortedBy { it.distance }
    }

    private fun calculateDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val R = 6371e3
        val φ1 = Math.toRadians(lat1)
        val φ2 = Math.toRadians(lat2)
        val Δφ = Math.toRadians(lat2 - lat1)
        val Δλ = Math.toRadians(lon2 - lon1)

        val a = Math.sin(Δφ / 2) * Math.sin(Δφ / 2) +
                Math.cos(φ1) * Math.cos(φ2) *
                Math.sin(Δλ / 2) * Math.sin(Δλ / 2)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))

        return R * c
    }

    private fun sortHotels(position: Int) {
        when (position) {
            0 -> hotelsList.sortByDescending { it.rating }
            1 -> hotelsList.sortBy { it.pricePerNight }
            2 -> hotelsList.sortBy { it.distance }
        }
        hotelAdapter.updateHotels(hotelsList)
    }

    private fun showHotelDetails(hotel: Hotel) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_hotel_details, null)

        val nameText = dialogView.findViewById<TextView>(R.id.hotelName)
        val ratingText = dialogView.findViewById<TextView>(R.id.hotelRating)
        val distanceText = dialogView.findViewById<TextView>(R.id.hotelDistance)
        val priceText = dialogView.findViewById<TextView>(R.id.hotelPrice)
        val addressText = dialogView.findViewById<TextView>(R.id.hotelAddress)
        val phoneText = dialogView.findViewById<TextView>(R.id.hotelPhone)
        val amenitiesContainer = dialogView.findViewById<LinearLayout>(R.id.amenitiesContainer)
        val bookBtn = dialogView.findViewById<Button>(R.id.bookNowBtn)
        val directionsBtn = dialogView.findViewById<Button>(R.id.directionsBtn)
        val callBtn = dialogView.findViewById<Button>(R.id.callHotelBtn)

        nameText.text = hotel.name

        val formattedRating = String.format("%.1f", hotel.rating)
        ratingText.text = if (hotel.rating > 0) "⭐ $formattedRating" else "⭐ Not rated"

        val formattedDistance = if (hotel.distance < 1000)
            "${hotel.distance.toInt()} meters away"
        else "${DecimalFormat("#.#").format(hotel.distance / 1000)} km away"
        distanceText.text = "📍 $formattedDistance"

        if (hotel.pricePerNight > 0) {
            priceText.text = "💰 BDT ${String.format("%.0f", hotel.pricePerNight)}/night"
        } else {
            priceText.text = "💰 Price not specified"
        }

        addressText.text = "🏠 ${hotel.address}"

        if (hotel.phone.isNotEmpty()) {
            phoneText.text = "📞 ${hotel.phone}"
            phoneText.visibility = View.VISIBLE
            callBtn.visibility = View.VISIBLE
        } else {
            phoneText.visibility = View.GONE
            callBtn.visibility = View.GONE
        }

        amenitiesContainer.removeAllViews()
        for (amenity in hotel.amenities) {
            val amenityChip = TextView(this).apply {
                text = " ✓ $amenity"
                textSize = 12f
                setTextColor(resources.getColor(R.color.navy_primary))
                setPadding(8, 4, 8, 4)
                setBackgroundResource(R.drawable.medical_badge)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 8, 8) }
            }
            amenitiesContainer.addView(amenityChip)
        }

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        bookBtn.setOnClickListener {
            dialog.dismiss()
            showBookingOptions(hotel)
        }

        directionsBtn.setOnClickListener {
            val uri = Uri.parse(
                "https://www.google.com/maps/dir/$currentLatitude,$currentLongitude/${hotel.latitude},${hotel.longitude}"
            )
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }

        callBtn.setOnClickListener {
            if (hotel.phone.isNotEmpty()) {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${hotel.phone}")))
            }
        }

        dialog.show()
    }

    // ========== Booking Options ==========
    private fun showBookingOptions(hotel: Hotel) {
        val options = mutableListOf("📝 Book in App")
        if (hotel.phone.isNotEmpty()) options.add("📞 Call Hotel")
        options.add("🌐 Book on Booking.com")
        options.add("🚗 Book a Ride (Uber / Pathao)")

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Book ${hotel.name}")
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "📝 Book in App" -> openBookingActivity(hotel)
                    "📞 Call Hotel" ->
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${hotel.phone}")))
                    "🌐 Book on Booking.com" -> {
                        val q = Uri.encode("${hotel.name} ${hotel.address}")
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://www.booking.com/searchresults.html?ss=$q")
                            )
                        )
                    }
                    "🚗 Book a Ride (Uber / Pathao)" -> bookRideToHotel(hotel)
                }
            }
            .show()
    }

    private fun openBookingActivity(hotel: Hotel) {
        val i = Intent(this, HotelBookingActivity::class.java).apply {
            putExtra("hotel_id", hotel.id)
            putExtra("hotel_name", hotel.name)
            putExtra("hotel_address", hotel.address)
            putExtra("hotel_phone", hotel.phone)
            putExtra("hotel_lat", hotel.latitude)
            putExtra("hotel_lon", hotel.longitude)
            putExtra("hotel_price", hotel.pricePerNight)
        }
        startActivity(i)
    }

    private fun bookRideToHotel(hotel: Hotel) {
        val options = arrayOf("🚗 Uber", "🛺 Pathao", "Cancel")

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Book Ride to Hotel")
            .setMessage("Choose a ride service to reach:\n${hotel.name}")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val uberUri = Uri.parse(
                            "uber://?action=setPickup&pickup=my_location" +
                                    "&dropoff[latitude]=${hotel.latitude}" +
                                    "&dropoff[longitude]=${hotel.longitude}" +
                                    "&dropoff[nickname]=${Uri.encode(hotel.name)}"
                        )
                        val intent = Intent(Intent.ACTION_VIEW, uberUri)
                        if (intent.resolveActivity(packageManager) != null) startActivity(intent)
                        else {
                            val web = Uri.parse(
                                "https://m.uber.com/ul/?action=setPickup&pickup=my_location" +
                                        "&dropoff[latitude]=${hotel.latitude}" +
                                        "&dropoff[longitude]=${hotel.longitude}"
                            )
                            startActivity(Intent(Intent.ACTION_VIEW, web))
                        }
                    }
                    1 -> {
                        val pathaoUri = Uri.parse(
                            "pathao://ride?destination_lat=${hotel.latitude}" +
                                    "&destination_lng=${hotel.longitude}" +
                                    "&destination_name=${Uri.encode(hotel.name)}"
                        )
                        val intent = Intent(Intent.ACTION_VIEW, pathaoUri)
                        if (intent.resolveActivity(packageManager) != null) startActivity(intent)
                        else Toast.makeText(
                            this,
                            "Pathao not installed",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            LOCATION_PERMISSION_REQUEST -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    getCurrentLocation()
                } else {
                    searchHotels()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}