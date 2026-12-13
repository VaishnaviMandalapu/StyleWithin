
package com.example.stylewithinapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlin.coroutines.resume

// Sprint 4: every weather request goes through here so we only ever use secure HTTPS.
private fun readJsonFromHttps(url: String): JSONObject {
    require(url.startsWith("https://", ignoreCase = true)) {
        "Only secure HTTPS weather requests are allowed."
    }
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/json")
    }
    return try {
        val status = connection.responseCode
        if (status !in 200..299) {
            throw IllegalStateException("Weather service returned HTTP $status. Please try again.")
        }
        connection.inputStream.bufferedReader().use { reader ->
            JSONObject(reader.readText())
        }
    } finally {
        connection.disconnect()
    }
}

// One weather reading from the Open-Meteo service.
private data class WeatherInfo(
    val city: String,
    val temperature: Double,
    val code: Int,
    val rain: Double
)

// Turn a city name into coordinates (geocoding), then ask for the weather there.
private suspend fun loadWeather(city: String): WeatherInfo =
    withContext(Dispatchers.IO) {

        val encodedCity = URLEncoder.encode(city.trim(), "UTF-8")

        val geo = readJsonFromHttps(
            "https://geocoding-api.open-meteo.com/v1/search" +
                    "?name=$encodedCity&count=1&language=en&format=json"
        )

        val result = geo.optJSONArray("results")
            ?.optJSONObject(0)
            ?: error("Location not found. Try another city.")

        val latitude = result.getDouble("latitude")
        val longitude = result.getDouble("longitude")
        val displayCity = result.optString("name", city)

        loadWeatherCoordinates(
            latitude = latitude,
            longitude = longitude,
            cityName = displayCity
        )
    }

// Ask Open-Meteo for the current weather at these coordinates (no API key needed).
private suspend fun loadWeatherCoordinates(
    latitude: Double,
    longitude: Double,
    cityName: String
): WeatherInfo = withContext(Dispatchers.IO) {

    val weatherUrl =
        "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$latitude" +
                "&longitude=$longitude" +
                "&current=temperature_2m,weather_code,rain" +
                "&temperature_unit=celsius"

    val weatherJson = readJsonFromHttps(weatherUrl)
    val current = weatherJson.getJSONObject("current")

    WeatherInfo(
        city = cityName,
        temperature = current.getDouble("temperature_2m"),
        code = current.getInt("weather_code"),
        rain = current.optDouble("rain", 0.0)
    )
}

// Sprint 4/5: small offline cache. We keep only the last weather reading
// (city, temperature, weather code, rain and the time) in private preferences.
// We never save the user's latitude or longitude.
private const val WEATHER_CACHE = "stylewithin_weather_cache"

private fun saveWeatherCache(context: Context, info: WeatherInfo) {
    context.getSharedPreferences(WEATHER_CACHE, Context.MODE_PRIVATE)
        .edit()
        .putString("city", info.city)
        .putString("temperature", info.temperature.toString())
        .putInt("code", info.code)
        .putString("rain", info.rain.toString())
        .putLong("savedAt", System.currentTimeMillis())
        .apply()
}

// Gives back the saved weather and the time it was saved, or null if there is none yet.
private fun loadSavedWeather(context: Context): Pair<WeatherInfo, Long>? {
    val prefs = context.getSharedPreferences(WEATHER_CACHE, Context.MODE_PRIVATE)
    val city = prefs.getString("city", null) ?: return null
    val temperature = prefs.getString("temperature", null)?.toDoubleOrNull() ?: return null
    val rain = prefs.getString("rain", null)?.toDoubleOrNull() ?: 0.0
    val savedAt = prefs.getLong("savedAt", 0L)
    return WeatherInfo(city, temperature, prefs.getInt("code", 0), rain) to savedAt
}

// Turn the Open-Meteo weather code into words the user can read.
private fun weatherDescription(code: Int): String =
    when (code) {
        0 -> "Clear sky"
        1, 2 -> "Mostly clear"
        3 -> "Cloudy"
        45, 48 -> "Foggy"
        in 51..67 -> "Drizzle or rain"
        in 71..77 -> "Snow"
        in 80..82 -> "Rain showers"
        in 85..86 -> "Snow showers"
        in 95..99 -> "Thunderstorm"
        else -> "Changeable weather"
    }

// Check if the user has already allowed (approximate) location.
private fun getLocationPermission(context: Context): Boolean {
    return context.checkSelfPermission(
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
}

// Sprint 4: get ONE approximate location (not continuous tracking) to save battery.
// It gives up after 20 seconds and the listener is always removed afterwards.
private suspend fun getCurrentLocation(context: Context): Location =
    withTimeout(20_000L) {

        val locationManager =
            context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

        if (!getLocationPermission(context)) {
            error("Location permission was not granted.")
        }

        // Approximate location is sufficient for city-level weather advice.
        val providers = listOf(LocationManager.NETWORK_PROVIDER)

        // Use a recent location immediately if Android already has one.
        for (provider in providers) {
            try {
                if (locationManager.isProviderEnabled(provider)) {
                    val lastLocation =
                        locationManager.getLastKnownLocation(provider)

                    if (lastLocation != null &&
                        System.currentTimeMillis() - lastLocation.time <= 30 * 60 * 1000L
                    ) {
                        return@withTimeout lastLocation
                    }
                }
            } catch (_: SecurityException) {
            }
        }

        // Otherwise request a fresh location.
        suspendCancellableCoroutine { continuation ->

            var activeProvider: String? = null

            val listener = object : LocationListener {

                override fun onLocationChanged(location: Location) {
                    // Stop listening straight away so the phone isn't kept busy.
                    try {
                        locationManager.removeUpdates(this)
                    } catch (_: Exception) {
                    }
                    if (continuation.isActive) {
                        continuation.resume(location)
                    }
                }

                @Deprecated("Deprecated by Android")
                override fun onStatusChanged(
                    provider: String?,
                    status: Int,
                    extras: android.os.Bundle?
                ) {
                }

                override fun onProviderEnabled(provider: String) {
                }

                override fun onProviderDisabled(provider: String) {
                }
            }

            try {
                for (provider in providers) {
                    try {
                        if (locationManager.isProviderEnabled(provider)) {
                            activeProvider = provider

                            locationManager.requestLocationUpdates(
                                provider,
                                0L,
                                0f,
                                listener,
                                Looper.getMainLooper()
                            )

                            break
                        }
                    } catch (_: Exception) {
                    }
                }

                if (activeProvider == null) {
                    continuation.resumeWith(
                        Result.failure(
                            Exception(
                                "Location is unavailable. " +
                                        "Please enter a city manually."
                            )
                        )
                    )
                }

            } catch (e: SecurityException) {
                continuation.resumeWith(
                    Result.failure(
                        Exception("Location permission is required.")
                    )
                )
            }

            continuation.invokeOnCancellation {
                try {
                    locationManager.removeUpdates(listener)
                } catch (_: Exception) {
                }
            }
        }
    }

private fun occasionMatches(
    item: ClothingItem,
    occasion: String
): Boolean {

    val name = item.name.lowercase()
    val category = item.category.lowercase()
    val style = item.style.lowercase()

    return when (occasion) {

        "College", "Casual Day", "Outing" ->
            style.contains("casual") ||
                    name.contains("jean") ||
                    name.contains("t-shirt") ||
                    category.contains("top") ||
                    category.contains("bottom") ||
                    category.contains("shoe")

        "Work" ->
            style.contains("formal") ||
                    style.contains("smart") ||
                    name.contains("shirt") ||
                    name.contains("trouser") ||
                    name.contains("blazer")

        "Dinner", "Date" ->
            style.contains("formal") ||
                    style.contains("smart") ||
                    style.contains("party") ||
                    name.contains("dress") ||
                    name.contains("shirt")

        "Movie" ->
            style.contains("casual") ||
                    category.contains("top") ||
                    category.contains("bottom")

        "Party", "Wedding" ->
            style.contains("party") ||
                    style.contains("formal") ||
                    name.contains("dress") ||
                    name.contains("blazer")

        "Gym" ->
            category.contains("sport") ||
                    name.contains("gym") ||
                    name.contains("sport") ||
                    name.contains("legging")

        "Walking", "Travel" ->
            style.contains("casual") ||
                    category.contains("shoe") ||
                    category.contains("outer")

        else -> true
    }
}

private fun weatherMatches(
    item: ClothingItem,
    temperature: Double
): Boolean {

    val name = item.name.lowercase()
    val category = item.category.lowercase()

    val isOuterwear =
        category.contains("outer") ||
                name.contains("coat") ||
                name.contains("jacket") ||
                name.contains("sweater")

    val isWarmClothing =
        name.contains("coat") ||
                name.contains("jacket") ||
                name.contains("sweater") ||
                name.contains("hoodie") ||
                category.contains("outer")

    return when {

        temperature <= 8 ->
            isWarmClothing ||
                    category.contains("bottom") ||
                    category.contains("shoe")

        temperature <= 15 ->
            isOuterwear ||
                    category.contains("top") ||
                    category.contains("bottom") ||
                    category.contains("shoe")

        temperature > 23 ->
            !isOuterwear && (
                    category.contains("top") ||
                            category.contains("bottom") ||
                            category.contains("shoe") ||
                            category.contains("dress")
                    )

        else ->
            category.contains("top") ||
                    category.contains("bottom") ||
                    category.contains("shoe") ||
                    category.contains("dress")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
// Sprint 4: weather screen. Uses the user's location if they allow it,
// otherwise they can type a city. Suggestions use the weather and the occasion.
@Composable
fun WeatherScreen(
    items: List<ClothingItem>,
    onBack: () -> Unit
) {

    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    val plum = Color(0xFF704B68)
    val cream = Color(0xFFFAF6F3)

    var city by rememberSaveable { mutableStateOf("") }
    var weather by remember { mutableStateOf<WeatherInfo?>(null) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    // Shown when we have to use the saved weather because there is no internet.
    var offlineNotice by remember { mutableStateOf("") }

    var selectedOccasion by rememberSaveable {
        mutableStateOf("Casual Day")
    }

    var occasionExpanded by remember {
        mutableStateOf(false)
    }

    val occasions = listOf(
        "College",
        "Work",
        "Outing",
        "Dinner",
        "Date",
        "Movie",
        "Party",
        "Wedding",
        "Gym",
        "Walking",
        "Travel",
        "Casual Day"
    )

    // Use the last saved weather when the phone is offline.
    // Returns true if there was something saved to show.
    fun showSavedWeather(): Boolean {
        val saved = loadSavedWeather(context) ?: return false
        weather = saved.first
        val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            .format(Date(saved.second))
        offlineNotice = "No internet - showing your last saved weather (saved $time)."
        return true
    }

    // Weather for a city the user typed in.
    fun fetchWeatherForCity() {
        if (city.isBlank()) {
            error = "Please enter a city."
            return
        }

        loading = true
        error = ""
        offlineNotice = ""
        weather = null

        scope.launch {
            try {
                val result = loadWeather(city.trim())
                weather = result
                saveWeatherCache(context, result)
            } catch (e: IOException) {
                // No connection (or the server couldn't be reached).
                if (!showSavedWeather()) {
                    error = "No internet connection and no saved weather yet."
                }
            } catch (e: Exception) {
                error = e.message
                    ?: "Unable to load weather. Check your internet connection."
            } finally {
                loading = false
            }
        }
    }

    // Weather for where the user is right now (needs the location permission).
    fun fetchWeatherForLocation() {
        loading = true
        error = ""
        offlineNotice = ""
        weather = null

        scope.launch {
            try {
                val location = getCurrentLocation(context)

                val cityName = "Current Location"
                city = cityName

                val result = loadWeatherCoordinates(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    cityName = cityName
                )
                weather = result
                saveWeatherCache(context, result)

            } catch (e: IOException) {
                if (!showSavedWeather()) {
                    error = "No internet connection and no saved weather yet."
                }
            } catch (e: Exception) {
                error = e.message
                    ?: "Unable to get your location. Enter a city manually."
            } finally {
                loading = false
            }
        }
    }

    // Sprint 4: ask for location only when the user taps the button.
    // If they say no, we tell them to type a city instead.
    val locationPermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                fetchWeatherForLocation()
            } else {
                error = "Location permission denied. Please enter a city manually."
            }
        }

    Surface(
        color = cream,
        modifier = Modifier.fillMaxSize()
    ) {

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            TextButton(onClick = onBack) {
                Text("← Back to Wardrobe", color = plum)
            }

            Text(
                "Weather Stylist",
                color = plum,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Get outfit ideas based on your location, " +
                        "weather and occasion."
            )

            // Occasion selection
            Text(
                "Choose your occasion",
                fontWeight = FontWeight.SemiBold,
                color = plum
            )

            ExposedDropdownMenuBox(
                expanded = occasionExpanded,
                onExpandedChange = {
                    occasionExpanded = !occasionExpanded
                }
            ) {

                OutlinedTextField(
                    value = selectedOccasion,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Occasion") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(
                            expanded = occasionExpanded
                        )
                    },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )

                ExposedDropdownMenu(
                    expanded = occasionExpanded,
                    onDismissRequest = {
                        occasionExpanded = false
                    }
                ) {

                    occasions.forEach { occasion ->

                        DropdownMenuItem(
                            text = { Text(occasion) },
                            onClick = {
                                selectedOccasion = occasion
                                occasionExpanded = false
                            }
                        )
                    }
                }
            }

            // Automatic location
            Button(
                onClick = {

                    val coarseGranted =
                        context.checkSelfPermission(
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED

                    if (coarseGranted) {
                        fetchWeatherForLocation()
                    } else {
                        locationPermissionLauncher.launch(
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    }

                },
                enabled = !loading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = plum
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Use My Current Location")
            }

            Text(
                "If you deny location permission, you can still " +
                        "check the weather by entering a city.",
                style = MaterialTheme.typography.bodySmall
            )

            // Manual location fallback
            OutlinedTextField(
                value = city,
                onValueChange = {
                    city = it
                    error = ""
                },
                label = { Text("Enter a city (e.g. London)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Button(
                onClick = { fetchWeatherForCity() },
                enabled = !loading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = plum
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Get Weather for City")
            }

            if (loading) {
                CircularProgressIndicator(color = plum)
                Text("Getting weather information...")
            }

            if (error.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFFFE5E5)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        error,
                        modifier = Modifier.padding(14.dp),
                        color = Color(0xFF9B2424)
                    )
                }
            }

            if (offlineNotice.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFFFF4D6)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        offlineNotice,
                        modifier = Modifier.padding(14.dp),
                        color = Color(0xFF6B4E00)
                    )
                }
            }

            weather?.let { w ->

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {

                    Column(
                        Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {

                        Text(
                            w.city,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = plum
                        )

                        Text(
                            "${w.temperature.toInt()}°C",
                            style = MaterialTheme.typography.displaySmall,
                            color = plum
                        )

                        Text(
                            weatherDescription(w.code),
                            style = MaterialTheme.typography.titleMedium
                        )

                        if (w.rain > 0) {
                            Text("Rain currently: ${w.rain} mm")
                        }
                    }
                }

                val advice = when {
                    w.temperature <= 8 ->
                        "Cold weather: choose warm layers, a sweater and coat."

                    w.temperature <= 15 ->
                        "Cool weather: long sleeves and a light jacket are recommended."

                    w.temperature <= 23 ->
                        "Mild weather: a top and comfortable bottoms should work well."

                    else ->
                        "Warm weather: choose lightweight, breathable clothing."
                }

                val rainAdvice =
                    if (
                        w.rain > 0 ||
                        w.code in 51..67 ||
                        w.code in 80..82 ||
                        w.code in 95..99
                    ) {
                        " Rain is possible—consider a rain jacket and suitable shoes."
                    } else {
                        ""
                    }

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFEDE3EF)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {

                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {

                        Text(
                            "Weather advice",
                            fontWeight = FontWeight.Bold,
                            color = plum
                        )

                        Text(advice + rainAdvice)

                        Text(
                            "Outfit for $selectedOccasion",
                            fontWeight = FontWeight.Bold,
                            color = plum
                        )

                        val occasionItems = items.filter { item ->
                            occasionMatches(item, selectedOccasion)
                        }

                        val weatherItems = occasionItems.filter { item ->
                            weatherMatches(
                                item = item,
                                temperature = w.temperature
                            )
                        }

                        val recommendations =
                            if (weatherItems.isNotEmpty()) weatherItems
                            else occasionItems

                        if (recommendations.isEmpty()) {

                            Text(
                                "No matching clothing found. " +
                                        "Add more items to your wardrobe " +
                                        "for personalised outfit suggestions."
                            )

                        } else {

                            recommendations.take(6).forEach { item ->

                                Text(
                                    "• ${item.name} (${item.colour})"
                                )
                            }
                        }

                        if (weatherItems.isEmpty() &&
                            occasionItems.isNotEmpty()
                        ) {
                            Text(
                                "Showing occasion-matched items. " +
                                        "Add weather-appropriate clothes " +
                                        "for more specific suggestions.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Text(
                            "Suggestions are based on your selected " +
                                    "occasion and current weather.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            Text(
                "Weather information provided by Open-Meteo.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.DarkGray
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun WeatherScreenPreview() {
    MaterialTheme {
        WeatherScreen(
            items = listOf(
                ClothingItem(
                    name = "White T-Shirt",
                    category = "Tops",
                    colour = "White",
                    style = "Casual"
                ),
                ClothingItem(
                    name = "Blue Jeans",
                    category = "Bottoms",
                    colour = "Blue",
                    style = "Casual"
                ),
                ClothingItem(
                    name = "Red Jacket",
                    category = "Outerwear",
                    colour = "Red",
                    style = "Casual"
                ),
                ClothingItem(
                    name = "Black Shoes",
                    category = "Shoes",
                    colour = "Black",
                    style = "Casual"
                )
            ),
            onBack = {}
        )
    }
}
