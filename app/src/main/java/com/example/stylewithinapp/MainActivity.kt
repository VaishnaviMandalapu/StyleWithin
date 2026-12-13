package com.example.stylewithinapp

import android.os.Bundle
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.FileOutputStream


import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import com.example.stylewithinapp.ui.theme.StylewithinAppTheme
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.UserProfileChangeRequest


private val Cream = Color(0xFFFAF6F3)
private val Plum = Color(0xFF704B68)
private val MutedText = Color(0xFF756B69)

// Represents one item saved in the StyleWithin wardrobe.
data class ClothingItem(
    val id: Long = 0,
    val name: String,
    val category: String,
    val colour: String,
    val photoPath: String? = null,
    val style: String = "Casual"
)

// The whole app lives in one activity. Screens are Jetpack Compose functions below.
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Export bundled demonstration clothing photos once, off the main thread.
        // A failed/partial import is retried on the next app launch without duplicates.
        lifecycleScope.launch {
            SamplePhotoImporter.importIfNeeded(applicationContext)
        }

        setContent {
            StylewithinAppTheme(dynamicColor = false) {
                // Sprint 1: show the splash screen for 1 second, then start the app.
                var showSplash by rememberSaveable { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    delay(1_000L)
                    showSplash = false
                }
                if (showSplash) {
                    StyleWithinSplashScreen()
                } else {
                    StyleWithinApp()
                }
            }
        }
    }
}

// Main app logic. We move between screens with simple true/false flags
// and pass the wardrobe items to each screen as parameters.
@Composable
fun StyleWithinApp() {

    // Get the Android context so we can open our local database.
    val context = LocalContext.current

    // Create the database once while the app is running.
    val database = remember { WardrobeDatabase(context) }
    DisposableEffect(database) {
        onDispose { database.close() }
    }

    var showLogin by rememberSaveable { mutableStateOf(false) }
    // Sprint 1/5: Firebase remembers the signed-in user, so we start logged in if there is one.
    var isLoggedIn by rememberSaveable {
        mutableStateOf(FirebaseAuth.getInstance().currentUser != null)
    }
    var selectedCategory by rememberSaveable { mutableStateOf("") }
    var showAddClothing by rememberSaveable { mutableStateOf(false) }
    var showRecommendations by rememberSaveable { mutableStateOf(false) }
    var showWeather by rememberSaveable { mutableStateOf(false) }

    // Optional fashion inspiration preference; it never filters or restricts wardrobe items.
    val preferenceStore = remember {
        context.getSharedPreferences("stylewithin_preferences", android.content.Context.MODE_PRIVATE)
    }
    var fashionPreference by rememberSaveable {
        mutableStateOf(preferenceStore.getString("fashion_preference", "No preference") ?: "No preference")
    }

    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    var submitted by remember { mutableStateOf(false) }
    // True while we wait for Firebase, so the button can't be pressed twice.
    var authBusy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    // Load saved clothing from SQLite when the screen starts.
    var clothingItems by remember {
        mutableStateOf(
            database.getAllClothing().map { record ->
                ClothingItem(
                    id = record.id,
                    name = record.name,
                    category = record.category,
                    colour = record.colour,
                    photoPath = record.photoPath,
                    style = record.style
                )
            }
        )
    }

    // Reload the wardrobe after saving a new item.
    fun refreshClothing() {
        clothingItems = database.getAllClothing().map { record ->
            ClothingItem(
                id = record.id,
                name = record.name,
                category = record.category,
                colour = record.colour,
                photoPath = record.photoPath,
                style = record.style
            )
        }
    }

    // Sprint 1: check the email looks like name@site.com
    val validEmail = email.matches(
        Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    )

    // Sprint 1: password needs 8+ characters with upper case, lower case, a number and a special character
    val validPassword =
        password.length >= 8 &&
                password.any { it.isUpperCase() } &&
                password.any { it.isLowerCase() } &&
                password.any { it.isDigit() } &&
                password.any { !it.isLetterOrDigit() }

    if (isLoggedIn) {

        if (showWeather) {
            WeatherScreen(items = clothingItems, onBack = { showWeather = false })

        } else if (showRecommendations) {
            OutfitRecommendationScreen(
                items = clothingItems,
                onBack = {
                    showRecommendations = false
                }
            )

        } else if (showAddClothing) {
            AddClothingScreen(
                category = selectedCategory,
                onBack = {
                    showAddClothing = false
                },
                onSave = { item ->

                    // Store the clothing details in the database.
                    database.addClothing(
                        name = item.name,
                        category = item.category,
                        colour = item.colour,
                        photoPath = item.photoPath,
                        style = item.style
                    )

                    // Refresh the screen so the new item appears.
                    refreshClothing()
                    showAddClothing = false
                }
            )

        } else if (
            selectedCategory.isNotEmpty() &&
            selectedCategory != "WARDROBE"
        ) {

            CategoryScreen(
                category = selectedCategory,
                items = clothingItems.filter {
                    it.category == selectedCategory
                },
                onBack = {
                    selectedCategory = "WARDROBE"
                },
                onAddClothing = {
                    showAddClothing = true
                },
                onDeleteClothing = { item ->
                    database.deleteClothing(item.id)
                    refreshClothing()
                },
                onLogout = {
                    // Logout: clear what was typed and go back to the login screen.
                    FirebaseAuth.getInstance().signOut()
                    isLoggedIn = false
                    selectedCategory = ""
                    showAddClothing = false
                    showLogin = true
                    fullName = ""
                    email = ""
                    password = ""
                    message = "Successfully logged out!"
                }
            )

        } else if (selectedCategory == "WARDROBE" &&
            !showAddClothing && !showRecommendations
            ) {

            WardrobeScreen(
                selectedFashionPreference = fashionPreference,
                onFashionPreferenceChange = { preference ->
                    fashionPreference = preference
                    preferenceStore.edit().putString("fashion_preference", preference).apply()
                },
                onOpenRecommendations = {
                    showRecommendations = true
                },
                onOpenWeather = { showWeather = true },
                onCategorySelected = {
                    selectedCategory = it
                },
                onLogout = {
                    // Logout: clear what was typed and go back to the login screen.
                    FirebaseAuth.getInstance().signOut()
                    isLoggedIn = false
                    selectedCategory = ""
                    showLogin = true
                    fullName = ""
                    email = ""
                    password = ""
                    message = "Successfully logged out!"
                }
            )

        } else {

            WelcomeScreen(
                onOpenWardrobe = {},
                onLogout = {
                    // Logout: clear what was typed and go back to the login screen.
                    FirebaseAuth.getInstance().signOut()
                    isLoggedIn = false
                    showLogin = true
                    fullName = ""
                    email = ""
                    password = ""
                    message = "Successfully logged out!"
                },
                onOpenWardrobeActual = {
                    selectedCategory = "WARDROBE"
                }
            )
        }

    } else {

        AuthenticationScreen(
            showLogin = showLogin,
            fullName = fullName,
            email = email,
            password = password,
            message = message,
            submitted = submitted,
            onFullNameChange = {
                fullName = it
                message = ""
            },
            onEmailChange = {
                email = it
                message = ""
            },
            onPasswordChange = {
                password = it
                message = ""
            },
            onToggleLogin = {
                showLogin = !showLogin
                submitted = false
                message = ""
                password = ""
            },
            onSubmit = {
                submitted = true
                message = ""

                // Only continue if the form passed the checks above
                // and we are not already waiting for Firebase.
                if (
                    validEmail &&
                    validPassword &&
                    (showLogin || fullName.isNotBlank()) &&
                    !authBusy
                ) {
                    val auth = FirebaseAuth.getInstance()
                    authBusy = true
                    message = "Please wait..."

                    if (showLogin) {
                        // Login: Firebase checks the email and password over HTTPS.
                        auth.signInWithEmailAndPassword(email.trim(), password)
                            .addOnCompleteListener { task ->
                                authBusy = false
                                if (task.isSuccessful) {
                                    isLoggedIn = true
                                    selectedCategory = ""
                                    message = ""
                                    password = ""
                                } else {
                                    message = authErrorMessage(task.exception)
                                }
                            }
                    } else {
                        // Register: Firebase stores the account. The app never saves the password.
                        auth.createUserWithEmailAndPassword(email.trim(), password)
                            .addOnCompleteListener { task ->
                                if (task.isSuccessful) {
                                    // Finish: sign out so the user logs in on the next screen.
                                    fun finishRegistration() {
                                        auth.signOut()
                                        authBusy = false
                                        showLogin = true
                                        password = ""
                                        message = "Account created. Please log in."
                                    }

                                    // Save the full name on the account first.
                                    val user = auth.currentUser
                                    if (user != null) {
                                        val profile = UserProfileChangeRequest.Builder()
                                            .setDisplayName(fullName.trim())
                                            .build()
                                        user.updateProfile(profile)
                                            .addOnCompleteListener { finishRegistration() }
                                    } else {
                                        finishRegistration()
                                    }
                                } else {
                                    authBusy = false
                                    message = authErrorMessage(task.exception)
                                }
                            }
                    }
                }
            },
            nameError = submitted && !showLogin && fullName.isBlank(),
            emailError = submitted && !validEmail,
            passwordError = submitted && !validPassword
        )
    }
}



// Turn a Firebase error into a short message the user can understand.
private fun authErrorMessage(error: Exception?): String = when (error) {
    is FirebaseNetworkException ->
        "No internet connection. Please check it and try again."
    is FirebaseAuthInvalidUserException,
    is FirebaseAuthInvalidCredentialsException ->
        "Email or password is incorrect. Register first if this is your first visit."
    is FirebaseAuthUserCollisionException ->
        "An account with this email already exists. Please log in."
    else ->
        "Something went wrong. Please try again."
}

@Composable
fun StyleWithinSplashScreen() {
    Surface(modifier = Modifier.fillMaxSize(), color = Cream) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.stylewithin_logo),
                contentDescription = "StyleWithin logo",
                modifier = Modifier.size(150.dp),
                contentScale = ContentScale.Fit
            )
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                "StyleWithin",
                color = Plum,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold
            )
            Text("Your wardrobe. Your style.", color = MutedText)
        }
    }
}

// Sprint 1: register / login form. The password box is masked and errors show under each field.
@Composable
fun AuthenticationScreen(
    showLogin: Boolean,
    fullName: String,
    email: String,
    password: String,
    message: String,
    submitted: Boolean,
    nameError: Boolean,
    emailError: Boolean,
    passwordError: Boolean,
    onFullNameChange: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onToggleLogin: () -> Unit,
    onSubmit: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Cream
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                if (showLogin) "Welcome Back" else "Create Account",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = Plum
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (showLogin && message.isNotEmpty()) {
                Text(message, color = Plum)
            }

            Text(
                if (showLogin)
                    "Continue to the StyleWithin prototype."
                else
                    "Explore the StyleWithin prototype.",
                color = MutedText
            )

            Spacer(modifier = Modifier.height(28.dp))

            if (!showLogin) {
                OutlinedTextField(
                    value = fullName,
                    onValueChange = onFullNameChange,
                    label = { Text("Full name") },
                    singleLine = true,
                    isError = nameError,
                    modifier = Modifier.fillMaxWidth()
                )

                if (nameError) {
                    ErrorText("Please enter your full name.")
                }

                Spacer(modifier = Modifier.height(14.dp))
            }

            OutlinedTextField(
                value = email,
                onValueChange = onEmailChange,
                label = { Text("Email address") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email
                ),
                isError = emailError,
                modifier = Modifier.fillMaxWidth()
            )

            if (emailError) {
                ErrorText("Please enter a valid email address.")
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password
                ),
                isError = passwordError,
                modifier = Modifier.fillMaxWidth()
            )

            if (passwordError) {
                ErrorText(
                    "Use 8+ characters with uppercase, lowercase, a number and a special character."
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Plum
                )
            ) {
                Text(if (showLogin) "Login" else "Create Account")
            }

            if (message.isNotEmpty() && !showLogin) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(message, color = Plum)
            }

            TextButton(onClick = onToggleLogin) {
                Text(
                    if (showLogin)
                        "Don't have an account? Register"
                    else
                        "Already have an account? Login",
                    color = Plum
                )
            }
        }
    }
}

// Sprint 1: welcome screen with the logo, tagline and a logout button.
@Composable
fun WelcomeScreen(
    onOpenWardrobe: () -> Unit,
    onLogout: () -> Unit,
    onOpenWardrobeActual: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Cream
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onLogout) {
                    Text("↪ Logout", color = Plum)
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                "Welcome to StyleWithin!",
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                color = Plum
            )

            Spacer(modifier = Modifier.height(20.dp))

            Image(
                painter = painterResource(
                    id = R.drawable.stylewithin_logo
                ),
                contentDescription = "StyleWithin logo",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp),
                contentScale = ContentScale.Fit
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                "Discover the style within you.",
                color = MutedText
            )

            Spacer(modifier = Modifier.height(30.dp))

            Button(
                onClick = onOpenWardrobeActual,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Plum
                )
            ) {
                Text("My Wardrobe")
            }

            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

// Sprint 2: wardrobe home. Shows the categories and links to outfits and weather.
@Composable
fun WardrobeScreen(
    selectedFashionPreference: String,
    onFashionPreferenceChange: (String) -> Unit,
    onCategorySelected: (String) -> Unit,
    onLogout: () -> Unit,
    onOpenRecommendations: () -> Unit,
    onOpenWeather: () -> Unit
) {
    val categories = listOf(
        "Tops",
        "Bottoms",
        "Dresses",
        "Shoes",
        "Bags",
        "Jewellery",
        "Outerwear",
        "Other Accessories"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Cream
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "My Wardrobe",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = Plum
                )

                TextButton(onClick = onLogout) {
                    Text("Logout", color = Plum)
                }
            }

            Text(
                "Your clothes, your style.",
                color = MutedText
            )

            var preferenceMenuExpanded by remember { mutableStateOf(false) }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                "Fashion inspiration preference (optional)",
                color = Plum,
                fontWeight = FontWeight.SemiBold
            )
            Box {
                OutlinedButton(
                    onClick = { preferenceMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(selectedFashionPreference)
                }
                DropdownMenu(
                    expanded = preferenceMenuExpanded,
                    onDismissRequest = { preferenceMenuExpanded = false }
                ) {
                    listOf("Women's fashion", "Men's fashion", "Unisex", "No preference").forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                onFashionPreferenceChange(option)
                                preferenceMenuExpanded = false
                            }
                        )
                    }
                }
            }
            Text(
                "This only personalises inspiration. Every wardrobe item remains available.",
                color = MutedText,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onOpenRecommendations,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Plum
                )
            ) {
                Text("✨ Style Me – Get Outfit Ideas")
            }

            Button(
                onClick = onOpenWeather,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B9B7A))
            ) {
                Text("☁ Weather Stylist")
            }

            Spacer(modifier = Modifier.height(16.dp))
            Spacer(modifier = Modifier.height(24.dp))

            categories.chunked(2).forEach { rowCategories ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rowCategories.forEach { category ->
                        val image = when (category) {
                            "Tops" -> R.drawable.white_shirt
                            "Bottoms" -> R.drawable.black_sportswear
                            "Dresses" -> R.drawable.pinkfloral_dress
                            "Shoes" -> R.drawable.black_shoes
                            "Bags" -> R.drawable.beige_bags
                            "Jewellery" -> R.drawable.goldchain_accessories
                            "Outerwear" -> R.drawable.red_jacket
                            else -> R.drawable.white_shirt
                        }
                        Surface(
                            modifier = Modifier.weight(1f).clickable { onCategorySelected(category) },
                            shape = RoundedCornerShape(16.dp), color = Color.White, shadowElevation = 2.dp
                        ) {
                            Column {
                                Image(
                                    painter = painterResource(image), contentDescription = category,
                                    modifier = Modifier.fillMaxWidth().height(132.dp), contentScale = ContentScale.Crop
                                )
                                Text(category, modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Plum)
                            }
                        }
                    }
                    if (rowCategories.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}

// Sprint 2: shows the saved items in one category, with add and delete.
@Composable
fun CategoryScreen(
    category: String,
    items: List<ClothingItem>,
    onBack: () -> Unit,
    onAddClothing: () -> Unit,
    onDeleteClothing: (ClothingItem) -> Unit,
    onLogout: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Cream
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onBack) {
                    Text("← Back", color = Plum)
                }

                TextButton(onClick = onLogout) {
                    Text("Logout", color = Plum)
                }
            }

            Text(
                category,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = Plum
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                "Your $category collection",
                color = MutedText
            )

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onAddClothing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Plum
                )
            ) {
                Text("+ Add Clothing")
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (items.isEmpty()) {
                Text(
                    "No clothing items added yet.",
                    color = MutedText
                )
            } else {
                items.forEach { item ->
                    ClothingCard(item, onDelete = { onDeleteClothing(item) })
                }
            }
        }
    }
}


// Sprint 2: add a clothing item by hand, from the gallery or with the camera.
@Composable
fun AddClothingScreen(
    category: String,
    onBack: () -> Unit,
    onSave: (ClothingItem) -> Unit
) {
    val context = LocalContext.current

    var itemName by rememberSaveable { mutableStateOf("") }
    var colour by rememberSaveable { mutableStateOf("") }
    var photoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedStyle by rememberSaveable { mutableStateOf("Casual") }
    var styleMenuExpanded by remember { mutableStateOf(false) }
    var showError by remember { mutableStateOf(false) }
    var selectedMethod by rememberSaveable { mutableStateOf("Manual Entry") }
    var permissionMessage by remember { mutableStateOf("") }
    var selectedSample by rememberSaveable { mutableStateOf<String?>(null) }

    // Sample images included in the app.
    val sampleImages = when (category) {
        "Tops" -> listOf(
            "white_shirt" to "White Shirt"
        )

        "Dresses" -> listOf(
            "saree_dresses" to "Saree Dress",
            "black_dress" to "Black Dress",
            "pinkfloral_dress" to "Pink Floral Dress",
            "blue_dress" to "Blue Dress"
        )

        "Bags" -> listOf(
            "babypink_bags" to "Baby Pink Bag",
            "beige_bags" to "Beige Bag",
            "purple_bag" to "Purple Bag"
        )

        "Outerwear" -> listOf(
            "red_jacket" to "Red Jacket"
        )

        "Bottoms" -> listOf(
            "black_sportswear" to "Black Sportswear",
            "red_sportswear" to "Red Sportswear",
            "brown_sportswear" to "Brown Sportswear"
        )

        "Jewellery" -> listOf(
            "goldring_accessories" to "Gold Ring",
            "goldchain_accessories" to "Gold Chain"
        )

        "Shoes" -> listOf(
            "black_shoes" to "Black Shoes",
            "blue_shoes" to "Blue Shoes",
            "grey_shoes" to "Grey Shoes",
            "white_shoes" to "White Shoes"
        )

        else -> emptyList()
    }

    // Save a camera photo into the app's private folder so other apps can't see it.
    fun saveImageToApp(bitmap: Bitmap): String? {
        return try {
            val imageFolder = File(context.filesDir, "wardrobe_photos")
            if (!imageFolder.exists()) imageFolder.mkdirs()

            val imageFile = File(
                imageFolder,
                "clothing_${System.currentTimeMillis()}.jpg"
            )

            FileOutputStream(imageFile).use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
            }

            imageFile.absolutePath
        } catch (exception: Exception) {
            permissionMessage = "Could not save the photo."
            null
        }
    }

    // Sprint 2: Android Photo Picker, so we don't need any storage permission.
    // The user only shares the one photo they pick.
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->

        if (uri != null) {
            try {
                val imageFolder = File(context.filesDir, "wardrobe_photos")
                if (!imageFolder.exists()) imageFolder.mkdirs()

                val imageFile = File(
                    imageFolder,
                    "gallery_${System.currentTimeMillis()}.jpg"
                )

                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(imageFile).use { output ->
                        input.copyTo(output)
                    }
                }

                if (imageFile.exists() && imageFile.length() > 0) {
                    photoPath = imageFile.absolutePath
                    selectedSample = null
                    permissionMessage = ""
                } else {
                    permissionMessage = "Could not read the selected photo."
                }

            } catch (exception: Exception) {
                permissionMessage = "Could not save the selected photo."
            }
        }
    }

    // Camera selection (Sprint 2). Takes a small preview photo and saves it privately.
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->

        if (bitmap != null) {
            photoPath = saveImageToApp(bitmap)
            selectedSample = null
            permissionMessage = ""
        } else {
            permissionMessage = "No photo was taken."
        }
    }

    // Sprint 2: only ask for camera permission when the user taps "Take a Photo".
    // If they say no, they can still use the gallery or type the item in.
    val cameraPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->

            if (granted) {
                cameraLauncher.launch(null)
            } else {
                permissionMessage =
                    "Camera permission was denied. You can still add clothing manually or use the gallery."
            }
        }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Cream
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                TextButton(onClick = onBack) {
                    Text("← Back", color = Plum)
                }
            }

            Text(
                "Add Clothing",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Plum
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text("Category: $category", color = MutedText)

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                "Choose Clothing Style",
                color = Plum,
                fontWeight = FontWeight.SemiBold
            )

            Box {
                OutlinedButton(
                    onClick = { styleMenuExpanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(selectedStyle)
                }

                DropdownMenu(
                    expanded = styleMenuExpanded,
                    onDismissRequest = { styleMenuExpanded = false }
                ) {
                    listOf(
                        "Sportswear",
                        "Casual",
                        "Formal",
                        "Partywear",
                        "Traditional",
                        "Comfortable"
                    ).forEach { style ->
                        DropdownMenuItem(
                            text = { Text(style) },
                            onClick = {
                                selectedStyle = style
                                styleMenuExpanded = false
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                "Choose how to add your item",
                fontWeight = FontWeight.SemiBold,
                color = Plum
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    selectedMethod = "Manual Entry"
                    photoPath = null
                    selectedSample = null
                    permissionMessage = ""
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor =
                        if (selectedMethod == "Manual Entry") Plum
                        else MutedText
                )
            ) {
                Text("Manual Entry")
            }

            Button(
                onClick = {
                    selectedMethod = "Gallery"
                    selectedSample = null
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor =
                        if (selectedMethod == "Gallery") Plum
                        else MutedText
                )
            ) {
                Text("Upload from Gallery")
            }

            Button(
                onClick = {
                    selectedMethod = "Camera"
                    selectedSample = null

                    if (
                        context.checkSelfPermission(
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        cameraLauncher.launch(null)
                    } else {
                        cameraPermissionLauncher.launch(
                            Manifest.permission.CAMERA
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor =
                        if (selectedMethod == "Camera") Plum
                        else MutedText
                )
            ) {
                Text("Take a Photo")
            }

            // Sample images available inside the app.
            if (sampleImages.isNotEmpty()) {

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    "Or choose a sample image",
                    color = Plum,
                    fontWeight = FontWeight.SemiBold
                )

                sampleImages.forEach { (resourceName, displayName) ->

                    val imageId = remember(resourceName) {
                        context.resources.getIdentifier(
                            resourceName,
                            "drawable",
                            context.packageName
                        )
                    }

                    if (imageId != 0) {

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp)
                                .clickable {
                                    selectedSample = resourceName
                                    selectedMethod = "Sample Image"
                                    photoPath = "drawable:$resourceName"
                                    itemName = displayName

                                    colour = when (resourceName) {
                                        "white_shirt", "white_shoes" -> "White"
                                        "red_jacket", "red_sportswear" -> "Red"
                                        "black_shoes", "black_sportswear" -> "Black"
                                        "blue_shoes" -> "Blue"
                                        "grey_shoes" -> "Grey"
                                        else -> "Not specified"
                                    }

                                    permissionMessage = ""
                                    showError = false
                                }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {

                            Image(
                                painter = painterResource(imageId),
                                contentDescription = displayName,
                                modifier = Modifier.size(76.dp),
                                contentScale = ContentScale.Crop
                            )

                            Spacer(modifier = Modifier.width(12.dp))

                            Text(
                                displayName,
                                modifier = Modifier.weight(1f),
                                color = Plum
                            )

                            if (selectedSample == resourceName) {
                                Text(
                                    "Selected ✓",
                                    color = Plum,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (permissionMessage.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    permissionMessage,
                    color = Plum,
                    fontSize = 13.sp
                )
            }

            if (photoPath != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text("Photo selected", color = Plum)
                ClothingPhoto(photoPath = photoPath)
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Name and colour fields.
            if (
                selectedMethod == "Manual Entry" ||
                selectedMethod == "Sample Image"
            ) {

                OutlinedTextField(
                    value = itemName,
                    onValueChange = {
                        itemName = it
                        showError = false
                    },
                    label = { Text("Clothing name") },
                    placeholder = { Text("e.g. White T-shirt") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = colour,
                    onValueChange = {
                        colour = it
                        showError = false
                    },
                    label = { Text("Colour") },
                    placeholder = { Text("e.g. White") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (showError) {
                    Text(
                        "Please enter the clothing name and colour.",
                        color = Color.Red,
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    if (
                        selectedMethod in listOf(
                            "Manual Entry",
                            "Sample Image"
                        ) &&
                        (itemName.isBlank() || colour.isBlank())
                    ) {
                        showError = true
                    } else {
                        onSave(
                            ClothingItem(
                                name = itemName.ifBlank {
                                    "Gallery Item"
                                },
                                category = category,
                                colour = colour.ifBlank {
                                    "Not specified"
                                },
                                photoPath = photoPath,
                                style = selectedStyle
                            )
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Plum
                )
            ) {
                Text("Save Clothing")
            }
        }
    }
}


// One clothing item shown as a card.
@Composable
fun ClothingCard(
    item: ClothingItem,
    onDelete: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color.White,
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            // Show the saved photo if this item has one.
            if (item.photoPath != null) {
                ClothingPhoto(photoPath = item.photoPath)
                Spacer(modifier = Modifier.height(12.dp))
            }

            Text(
                item.name,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Plum
            )

            Text(
                "Colour: ${item.colour}",
                color = MutedText
            )
            if (onDelete != null) {
                TextButton(onClick = onDelete) {
                    Text("Remove from wardrobe", color = Color(0xFF9B2424))
                }
            }
        }
    }
}


// Loads a saved photo from the app's private folder without freezing the screen.
@Composable
fun ClothingPhoto(photoPath: String?) {
    val context = LocalContext.current

    if (photoPath.isNullOrBlank()) return

    // Display images bundled inside the app.
    if (photoPath.startsWith("drawable:")) {

        val resourceName = photoPath.substringAfter("drawable:")

        val imageId = remember(resourceName) {
            context.resources.getIdentifier(
                resourceName,
                "drawable",
                context.packageName
            )
        }

        if (imageId != 0) {
            Image(
                painter = painterResource(imageId),
                contentDescription = "Clothing photo",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                "Sample image could not be found.",
                color = MutedText
            )
        }

        return
    }

    // Display photos saved from the gallery or camera.
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = photoPath
    ) {
        value = withContext(Dispatchers.IO) {
            photoPath.let { path ->
                if (File(path).exists()) {
                    BitmapFactory.decodeFile(path)?.asImageBitmap()
                } else {
                    null
                }
            }
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = "Clothing photo",
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp),
            contentScale = ContentScale.Crop
        )
    } else {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
            color = Color(0xFFF0E9ED),
            shape = RoundedCornerShape(12.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("No photo available", color = MutedText)
            }
        }
    }
}


// Small red text used for form errors.
@Composable
fun ErrorText(message: String) {
    Text(
        text = message,
        color = Color(0xFF9C27B0),
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    )
}

// The built-in sample photos the user can pick from.
@Composable
fun SampleClothingImages(category: String) {

    // Select sample images based on the wardrobe category.
    val sampleImages = when (category) {
        "Tops" -> listOf(
            R.drawable.white_shirt
        )

        "Outerwear" -> listOf(
            R.drawable.red_jacket
        )

        else -> emptyList()
    }

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        if (sampleImages.isNotEmpty()) {
            Text(
                "Sample Clothing",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Plum
            )

            sampleImages.forEach { image ->
                Image(
                    painter = painterResource(id = image),
                    contentDescription = "Sample clothing image",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .padding(8.dp),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}


// Sprint 3: pick a style and occasion, then get colour-matched outfit ideas.
@Composable
fun OutfitRecommendationScreen(
    items: List<ClothingItem>,
    onBack: () -> Unit
) {
    val occasions = listOf(
        "College", "Work", "Outing", "Dinner", "Date",
        "Movie", "Party", "Wedding", "Gym",
        "Walking", "Travel", "Casual Day"
    )

    var selectedOccasion by rememberSaveable {
        mutableStateOf("College")
    }
    var expanded by remember {
        mutableStateOf(false)
    }
    var recommendedItems by remember {
        mutableStateOf<List<ClothingItem>>(emptyList())
    }
    var message by remember {
        mutableStateOf("")
    }
    var generationCount by rememberSaveable {
        mutableIntStateOf(0)
    }

    fun isColourMatch(first: String, second: String): Boolean {
        val neutralColours = listOf(
            "black", "white", "grey", "gray",
            "beige", "cream", "brown", "navy"
        )

        val colour1 = first.trim().lowercase()
        val colour2 = second.trim().lowercase()

        if (colour1 == colour2) return true

        if (colour1 in neutralColours ||
            colour2 in neutralColours
        ) return true

        val matchingGroups = listOf(
            listOf("blue", "navy", "denim"),
            listOf("red", "pink", "burgundy"),
            listOf("green", "olive", "khaki"),
            listOf("yellow", "orange", "mustard"),
            listOf("purple", "lilac", "lavender")
        )

        return matchingGroups.any { group ->
            colour1 in group && colour2 in group
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Cream
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp)
        ) {
            TextButton(onClick = onBack) {
                Text("← Back", color = Plum)
            }

            Text(
                "Style Me",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Plum
            )

            Text(
                "Discover an outfit from your wardrobe.",
                color = MutedText
            )

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                "Choose your occasion",
                color = Plum,
                fontWeight = FontWeight.SemiBold
            )

            Box {
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(selectedOccasion)
                }

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    occasions.forEach { occasion ->
                        DropdownMenuItem(
                            text = { Text(occasion) },
                            onClick = {
                                selectedOccasion = occasion
                                expanded = false
                                recommendedItems = emptyList()
                                message = ""
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    val preferredStyles = when (selectedOccasion) {
                        "Gym" -> listOf("Sportswear")

                        "College", "Casual Day", "Movie",
                        "Outing", "Walking", "Travel" ->
                            listOf("Casual", "Comfortable")

                        "Work" -> listOf("Formal")

                        "Dinner" ->
                            listOf("Casual", "Comfortable")

                        "Date", "Party" ->
                            listOf("Partywear")

                        "Wedding" ->
                            listOf("Traditional")

                        else -> listOf("Casual", "Comfortable")
                    }

                    val suitableItems = items.filter { item ->
                        preferredStyles.any { style ->
                            item.style.equals(style, ignoreCase = true)
                        }
                    }

                    val outfitOptions =
                        mutableListOf<List<ClothingItem>>()

                    var chosenStyle = ""

                    // Find a complete outfit using one style at a time.
                    for (style in preferredStyles) {

                        val styleTops = suitableItems.filter {
                            it.category.equals("Tops", true) &&
                                    it.style.equals(style, true)
                        }

                        val styleBottoms = suitableItems.filter {
                            it.category.equals("Bottoms", true) &&
                                    it.style.equals(style, true)
                        }

                        val styleDresses = suitableItems.filter {
                            it.category.equals("Dresses", true) &&
                                    it.style.equals(style, true)
                        }

                        val styleOptions =
                            mutableListOf<List<ClothingItem>>()

                        // Add dresses as complete outfits.
                        styleDresses.forEach { dress ->
                            styleOptions.add(listOf(dress))
                        }

                        // Match tops and bottoms with compatible colours.
                        styleTops.forEach { top ->
                            styleBottoms.forEach { bottom ->
                                if (
                                    isColourMatch(
                                        top.colour,
                                        bottom.colour
                                    )
                                ) {
                                    styleOptions.add(
                                        listOf(top, bottom)
                                    )
                                }
                            }
                        }

                        // Allow same-style combinations if colours
                        // do not match the basic colour rules.
                        if (styleOptions.isEmpty()) {
                            styleTops.forEach { top ->
                                styleBottoms.forEach { bottom ->
                                    styleOptions.add(
                                        listOf(top, bottom)
                                    )
                                }
                            }
                        }

                        if (styleOptions.isNotEmpty()) {
                            chosenStyle = style
                            outfitOptions.addAll(styleOptions)
                            break
                        }
                    }

                    if (outfitOptions.isEmpty()) {
                        recommendedItems = emptyList()

                        message =
                            "No suitable outfit found. Add a matching dress or matching top and bottom in the required style."

                    } else {
                        // Rotate between available outfit combinations.
                        val selectedIndex =
                            generationCount % outfitOptions.size

                        val selectedOutfit =
                            outfitOptions[selectedIndex].toMutableList()

                        // Select shoes with the same style.
                        val shoes = suitableItems.filter {
                            it.category.equals("Shoes", true) &&
                                    it.style.equals(chosenStyle, true)
                        }

                        if (shoes.isNotEmpty()) {
                            selectedOutfit.add(
                                shoes[generationCount % shoes.size]
                            )
                        }

                        // Add optional matching accessories.
                        if (selectedOccasion != "Gym") {
                            val accessories = suitableItems.filter { item ->
                                item.style.equals(chosenStyle, true) &&
                                        (
                                                item.category.equals("Bags", true) ||
                                                        item.category.equals("Jewellery", true) ||
                                                        item.category.equals("Outerwear", true) ||
                                                        item.category.equals(
                                                            "Other Accessories", true
                                                        )
                                                )
                            }

                            if (accessories.isNotEmpty()) {
                                selectedOutfit.add(
                                    accessories[
                                        generationCount % accessories.size
                                    ]
                                )
                            }
                        }

                        recommendedItems =
                            selectedOutfit.distinctBy { it.id }

                        generationCount++

                        message =
                            "Your $selectedOccasion outfit is ready!"
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Plum
                )
            ) {
                Text("Generate Outfit")
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (message.isNotEmpty()) {
                Text(
                    message,
                    color = Plum,
                    fontWeight = FontWeight.SemiBold
                )
            }

            recommendedItems.forEach { item ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color.White
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        if (!item.photoPath.isNullOrBlank()) {
                            ClothingPhoto(
                                photoPath = item.photoPath
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        Text(
                            item.name,
                            color = Plum,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )

                        Text(
                            "Category: ${item.category}",
                            color = MutedText
                        )
                        Text(
                            "Colour: ${item.colour}",
                            color = MutedText
                        )
                        Text(
                            "Style: ${item.style}",
                            color = MutedText
                        )
                    }
                }
            }
        }
    }
}




@Preview(showBackground = true, name = "StyleWithin splash")
@Composable
private fun StyleWithinSplashPreview() {
    StylewithinAppTheme(dynamicColor = false) {
        StyleWithinSplashScreen()
    }
}

@Preview(showBackground = true, name = "Clothing card")
@Composable
private fun ClothingCardPreview() {
    StylewithinAppTheme(dynamicColor = false) {
        ClothingCard(
            item = ClothingItem(
                name = "White shirt",
                category = "Tops",
                colour = "White",
                style = "Casual"
            )
        )
    }
}
