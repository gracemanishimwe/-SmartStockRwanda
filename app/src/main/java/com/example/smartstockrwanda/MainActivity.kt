package com.example.smartstockrwanda

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import android.widget.Toast
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope
import com.example.smartstockrwanda.data.*

data class StockProduct(val name: String, val quantity: Int, val minimum: Int, val unitCost: Long,
                        val sellingPrice: Long = 0, val supplier: String = "", val expiry: String = "", val stockedAt: Long = 0,
                        val id: String = UUID.randomUUID().toString(), val active: Boolean = true, val unit: String = "pieces",
                        val marketPrice: Long = 0, val demand14: Int = 0, val updatedAt: Long = System.currentTimeMillis())
data class StockTransaction(val kind: String, val name: String, val qty: Int, val amount: Long, val cost: Long, val time: Long,
                            val productId: String = "", val unit: String = "units", val id: String = UUID.randomUUID().toString())
private val mint = Color(0xFFE6F5F2)
private val pale = Color(0xFFF4F6FA)
private val teal = Color(0xFF087F8C)
private val ink = Color(0xFF202B3C)
private val muted = Color(0xFF697586)
private val brandNavy = Color(0xFF1C2E4A)
private val orange = Color(0xFFFFF1DE)
private val red = Color(0xFFFFE8E6)

class MainActivity : ComponentActivity() {
    private var pendingCsv = ""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingCsv = savedInstanceState?.getString("pendingCsv") ?: ""
        window.statusBarColor = pale.toArgb()
        window.navigationBarColor = Color.White.toArgb()
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val pref = getSharedPreferences("smartstock_local", Context.MODE_PRIVATE)
        val loadedProducts = readProducts(pref.getString("products", "[]") ?: "[]")
        val sampleNames = setOf("rice", "sugar", "cooking oil", "soap", "beans")
        val sampleExpiry = futureSampleExpiry()
        val normalizedProducts = loadedProducts.map { product ->
            val withExpiry = if (product.expiry.isBlank() && product.name.trim().lowercase(Locale.ROOT) in sampleNames) {
                product.copy(expiry = sampleExpiry, updatedAt = System.currentTimeMillis())
            } else product
            if ((expiryDays(withExpiry.expiry) ?: 999) < 0) withExpiry.copy(active = false, updatedAt = System.currentTimeMillis()) else withExpiry
        }
        val products = mutableStateListOf<StockProduct>().apply { addAll(normalizedProducts) }
        if (normalizedProducts != loadedProducts) pref.edit().putString("products", writeProducts(normalizedProducts)).apply()
        val tx = mutableStateListOf<StockTransaction>().apply { addAll(readTx(pref.getString("tx", "[]") ?: "[]")) }
        val capital = mutableLongStateOf(pref.getLong("capital", 0))
        val budget = mutableLongStateOf(pref.getLong("budget", 0))
        val language = mutableStateOf(pref.getString("language", "English") ?: "English")
        val shopName = mutableStateOf(pref.getString("shopName", "My Shop") ?: "My Shop")
        val defaultMinimum = mutableIntStateOf(pref.getInt("defaultMinimum", 5))
        val apiToken = mutableStateOf(pref.getString("apiToken", "") ?: "")
        val accountEmail = mutableStateOf(pref.getString("accountEmail", "") ?: "")
        val apiBaseUrl = mutableStateOf(pref.getString("apiBaseUrl", BuildConfig.SMARTSTOCK_API_BASE_URL) ?: BuildConfig.SMARTSTOCK_API_BASE_URL)
        val syncStatus = mutableStateOf("")
        val welcome = mutableStateOf(true)
        val saveReport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri == null) {
                Toast.makeText(this, "Report save cancelled", Toast.LENGTH_SHORT).show()
            } else {
                try {
                    val output = contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("The selected file could not be opened for writing")
                    output.bufferedWriter(Charsets.UTF_8).use { it.write("\uFEFF"); it.write(pendingCsv) }
                    Toast.makeText(this, "Report saved", Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    Toast.makeText(this, "Could not save report: " + (error.message ?: "unknown error"), Toast.LENGTH_LONG).show()
                }
            }
        }
        setContent { MaterialTheme {
            Dashboard(products, tx, capital.longValue, budget.longValue,
                { capital.longValue = it; pref.edit().putLong("capital", it).apply() },
                { budget.longValue = it; pref.edit().putLong("budget", it).apply() },
                language.value, { language.value = it; pref.edit().putString("language", it).apply() },
                shopName.value, { shopName.value = it; pref.edit().putString("shopName", it).apply() },
                defaultMinimum.intValue, { defaultMinimum.intValue = it; pref.edit().putInt("defaultMinimum", it).apply() },
                apiToken.value, accountEmail.value, syncStatus.value, apiBaseUrl.value,
                { value -> apiBaseUrl.value = value; pref.edit().putString("apiBaseUrl", value).apply() },
                { token, email, accountShop, isNewAccount ->
                    if (token.isBlank()) {
                        apiToken.value = ""
                        pref.edit().putString("apiToken", "").apply()
                    } else {
                        val previousEmail = pref.getString("accountEmail", "") ?: ""
                        val accountChanged = previousEmail.isNotBlank() && !previousEmail.equals(email, ignoreCase = true)
                        if (isNewAccount || accountChanged) {
                            products.clear()
                            tx.clear()
                            capital.longValue = 0L
                            budget.longValue = 0L
                            pref.edit()
                                .putString("products", "[]")
                                .putString("tx", "[]")
                                .putLong("capital", 0L)
                                .putLong("budget", 0L)
                                .apply()
                        }
                        apiToken.value = token
                        accountEmail.value = email
                        shopName.value = accountShop
                        pref.edit().putString("apiToken", token).putString("accountEmail", email).putString("shopName", accountShop).apply()
                    }
                },
                {
                    if (apiToken.value.isBlank()) {
                        syncStatus.value = "Sign in or create an account first."
                    } else {
                        syncStatus.value = "Syncing with MySQL…"
                        lifecycleScope.launch {
                            try {
                                val token = apiToken.value
                                val pulled = withContext(Dispatchers.IO) {
                                    RetrofitClient.api(apiBaseUrl.value).pull("Bearer $token")
                                }
                                if (!pulled.isSuccessful || pulled.body()?.success != true) {
                                    val serverMessage = try { JSONObject(pulled.errorBody()?.string().orEmpty()).optString("message").takeIf { it.isNotBlank() } } catch (_: Exception) { null }
                                    throw IllegalStateException(pulled.body()?.message ?: serverMessage ?: "Could not download records (${pulled.code()})")
                                }
                                val server = pulled.body()!!
                                val localProducts = products.toList()
                                val mergedProducts = (server.products.map { it.toLocalProduct() } + localProducts)
                                    .groupBy { it.id }.values.map { versions -> versions.maxBy { it.updatedAt } }
                                val mergedTransactions = (server.transactions.map { it.toLocalTransaction() } + tx.toList()).distinctBy { it.id }
                                val request = SyncPushRequest(
                                    shopName = shopName.value,
                                    capital = capital.longValue,
                                    budget = budget.longValue,
                                    products = mergedProducts.map { it.toSyncProduct() },
                                    transactions = mergedTransactions.map { it.toSyncTransaction() }
                                )
                                val pushed = withContext(Dispatchers.IO) { RetrofitClient.api(apiBaseUrl.value).push("Bearer $token", request) }
                                if (!pushed.isSuccessful || pushed.body()?.success != true) {
                                    val serverMessage = try { JSONObject(pushed.errorBody()?.string().orEmpty()).optString("message").takeIf { it.isNotBlank() } } catch (_: Exception) { null }
                                    throw IllegalStateException(pushed.body()?.message ?: serverMessage ?: "Could not upload records (${pushed.code()})")
                                }
                                val confirmed = withContext(Dispatchers.IO) { RetrofitClient.api(apiBaseUrl.value).pull("Bearer $token") }
                                if (!confirmed.isSuccessful || confirmed.body()?.success != true) {
                                    val serverMessage = try { JSONObject(confirmed.errorBody()?.string().orEmpty()).optString("message").takeIf { it.isNotBlank() } } catch (_: Exception) { null }
                                    throw IllegalStateException(confirmed.body()?.message ?: serverMessage ?: "Upload completed, but confirmation failed (${confirmed.code()})")
                                }
                                val finalData = confirmed.body()!!
                                products.clear(); products.addAll(finalData.products.map { it.toLocalProduct() })
                                tx.clear(); tx.addAll(finalData.transactions.map { it.toLocalTransaction() })
                                finalData.settings?.let { capital.longValue = it.capital; budget.longValue = it.budget }
                                finalData.shop?.shopName?.let { shopName.value = it }
                                pref.edit().putString("products", writeProducts(products)).putString("tx", writeTx(tx))
                                    .putLong("capital", capital.longValue).putLong("budget", budget.longValue)
                                    .putString("shopName", shopName.value).apply()
                                syncStatus.value = "Synced ${products.size} products and ${tx.size} records."
                            } catch (error: Exception) {
                                syncStatus.value = error.message ?: "Sync failed. Check the server address and connection."
                            }
                        }
                    }
                },
                welcome.value, {
                    welcome.value = false
                }, {
                    welcome.value = true
                },
                { filename, csv ->
                    pendingCsv = csv
                    try {
                        Toast.makeText(this, "Choose a folder, then tap Save", Toast.LENGTH_LONG).show()
                        saveReport.launch(filename)
                    } catch (error: Exception) {
                        Toast.makeText(this, "Could not open file picker: " + (error.message ?: "unknown error"), Toast.LENGTH_LONG).show()
                    }
                }) {
                pref.edit().putString("products", writeProducts(products)).putString("tx", writeTx(tx)).apply()
            }
        } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingCsv", pendingCsv)
        super.onSaveInstanceState(outState)
    }
}

private fun SyncProduct.toLocalProduct() = StockProduct(
    name = name, quantity = quantity, minimum = minimum, unitCost = unitCost,
    sellingPrice = sellingPrice, supplier = supplier, expiry = expiry, stockedAt = stockedAt,
    id = id, active = active, unit = unit, marketPrice = marketPrice, demand14 = demand14, updatedAt = updatedAt
)

private fun StockProduct.toSyncProduct() = SyncProduct(
    id = id, name = name, quantity = quantity, minimum = minimum, unitCost = unitCost,
    sellingPrice = sellingPrice, supplier = supplier, expiry = expiry, stockedAt = stockedAt,
    active = active, unit = unit, marketPrice = marketPrice, demand14 = demand14, updatedAt = updatedAt
)

private fun SyncTransaction.toLocalTransaction() = StockTransaction(
    kind = kind, name = name, qty = qty, amount = amount, cost = cost, time = time,
    productId = productId, unit = unit, id = id
)

private fun StockTransaction.toSyncTransaction() = SyncTransaction(
    id = id, kind = kind, name = name, qty = qty, amount = amount, cost = cost, time = time,
    productId = productId, unit = unit
)

@Composable
private fun DatabaseAccountPanel(
    token: String,
    email: String,
    shopName: String,
    syncStatus: String,
    apiBaseUrl: String,
    saveApiBaseUrl: (String) -> Unit,
    onSession: (String, String, String, Boolean) -> Unit,
    syncNow: () -> Unit
) {
    val registerMode = remember { mutableStateOf(false) }
    val fullName = remember { mutableStateOf("") }
    val emailInput = remember(email) { mutableStateOf(email) }
    val shopInput = remember(shopName) { mutableStateOf(shopName) }
    val location = remember { mutableStateOf("") }
    val password = remember { mutableStateOf("") }
    val confirmPassword = remember { mutableStateOf("") }
    val apiAddressInput = remember(apiBaseUrl) { mutableStateOf(apiBaseUrl) }
    val busy = remember { mutableStateOf(false) }
    val message = remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val syncing = syncStatus.startsWith("Syncing", ignoreCase = true)

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("MYSQL DATABASE ACCOUNT", color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(
            "Connect your owner account to save and synchronize shop records online.",
            color = muted, fontSize = 12.sp
        )
        OutlinedTextField(
            value = apiAddressInput.value,
            onValueChange = { apiAddressInput.value = it },
            label = { Text("Server / API address") },
            placeholder = { Text("http://10.0.2.2/smartstock/backend/api/") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            onClick = {
                saveApiBaseUrl(apiAddressInput.value.trim())
                message.value = "Server address saved."
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Save server address", color = teal) }

        if (token.isNotBlank()) {
            Text("Signed in as $email · $shopName", color = teal, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Local changes are saved on this device first. Sync uploads and downloads the shop records.",
                color = muted, fontSize = 11.sp
            )
            TextButton(onClick = { onSession("", "", shopName, false); message.value = "Signed out on this device." }) {
                Text("Sign out", color = muted)
            }
        } else {
            Text(
                if (registerMode.value) "Create an owner account" else "Sign in to your owner account",
                color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
            )
            if (registerMode.value) {
                OutlinedTextField(
                    value = fullName.value, onValueChange = { fullName.value = it },
                    label = { Text("Owner full name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = shopInput.value, onValueChange = { shopInput.value = it },
                    label = { Text("Shop name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = location.value, onValueChange = { location.value = it },
                    label = { Text("Location / district") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            OutlinedTextField(
                value = emailInput.value, onValueChange = { emailInput.value = it },
                label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password.value, onValueChange = { password.value = it },
                label = { Text("Password (at least 8 characters)") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            if (registerMode.value) {
                OutlinedTextField(
                    value = confirmPassword.value, onValueChange = { confirmPassword.value = it },
                    label = { Text("Confirm password") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = {
                    val baseUrl = apiAddressInput.value.trim()
                    if (baseUrl.isBlank()) {
                        message.value = "Please enter the server API address."
                    } else if (registerMode.value && (fullName.value.isBlank() || shopInput.value.isBlank() || location.value.isBlank())) {
                        message.value = "Please complete the owner name, shop name and location."
                    } else if (emailInput.value.isBlank()) {
                        message.value = "Please enter your email address."
                    } else if (password.value.length < 8) {
                        message.value = "Password must contain at least 8 characters."
                    } else if (registerMode.value && password.value != confirmPassword.value) {
                        message.value = "Password and confirmation password do not match."
                    } else {
                        saveApiBaseUrl(baseUrl)
                        val creatingAccount = registerMode.value
                        busy.value = true
                        message.value = "Connecting to database…"
                        scope.launch {
                            try {
                                val response = withContext(Dispatchers.IO) {
                                    if (creatingAccount) {
                                        RetrofitClient.api(baseUrl).register(
                                            RegisterRequest(
                                                fullName.value.trim(),
                                                emailInput.value.trim(),
                                                shopInput.value.trim(),
                                                location.value.trim(),
                                                password.value,
                                                confirmPassword.value
                                            )
                                        )
                                    } else {
                                        RetrofitClient.api(baseUrl).login(
                                            LoginRequest(
                                                email = emailInput.value.trim(),
                                                shopName = shopInput.value.trim(),
                                                password = password.value
                                            )
                                        )
                                    }
                                }
                                val body = response.body()
                                if (!response.isSuccessful || body?.success != true || body.token.isNullOrBlank()) {
                                    val rawError = response.errorBody()?.string().orEmpty()
                                    val serverMessage = try {
                                        if (rawError.isNotBlank()) JSONObject(rawError).optString("message").takeIf { it.isNotBlank() }
                                        else null
                                    } catch (_: Exception) { rawError.take(180).takeIf { it.isNotBlank() } }
                                    message.value = body?.message ?: serverMessage ?: when (response.code()) {
                                        401 -> "Login was rejected (HTTP 401). Check the email and password for this account."
                                        403 -> "This account is not assigned to a shop. Contact the administrator."
                                        404 -> "Login endpoint was not found. Check the API server address."
                                        else -> "Server returned HTTP ${response.code()}. Check the API setup."
                                    }
                                } else {
                                    onSession(
                                        body.token,
                                        body.user?.email ?: emailInput.value.trim(),
                                        body.shop?.shopName ?: shopInput.value.trim(),
                                        creatingAccount
                                    )
                                    password.value = ""
                                    confirmPassword.value = ""
                                    message.value = "Account connected successfully."
                                }
                            } catch (error: Exception) {
                                message.value = error.message ?: "Could not connect. Check the API address and network."
                            } finally {
                                busy.value = false
                            }
                        }
                    }
                },
                enabled = !busy.value,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = teal)
            ) {
                Text(
                    when {
                        busy.value -> "Please wait…"
                        registerMode.value -> "CREATE ACCOUNT"
                        else -> "SIGN IN"
                    },
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
            TextButton(
                onClick = {
                    registerMode.value = !registerMode.value
                    message.value = ""
                    password.value = ""
                    confirmPassword.value = ""
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (registerMode.value) "I already have an account — Sign in" else "New here? Create an account",
                    color = teal
                )
            }
        }

        if (message.value.isNotBlank()) {
            Text(
                message.value,
                color = if (message.value.contains("could not", true) || message.value.contains("HTTP", true) ||
                    message.value.contains("Please", true) || message.value.contains("do not match", true)) Color(0xFFAC3931) else teal,
                fontSize = 11.sp
            )
        }
        if (syncStatus.isNotBlank()) {
            Text(
                syncStatus,
                color = if (syncStatus.contains("fail", true) || syncStatus.contains("expired", true)) Color(0xFFAC3931) else teal,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun WelcomeScreen(shopName: String, language: String, onNext: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = pale) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color.White).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.smartstock_logo),
                    contentDescription = "SmartStock Rwanda Logo",
                    modifier = Modifier.fillMaxWidth().height(205.dp)
                        .clip(RoundedCornerShape(22.dp)),
                    contentScale = ContentScale.Fit
                )
                Text("SMARTSTOCK RWANDA", color = brandNavy, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    tr("Welcome to your smart shop manager", language),
                    color = ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                if (shopName.isNotBlank()) {
                    Text(shopName, color = teal, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    tr("Manage your products, track stock levels and record daily sales with ease.\nMake smarter restocking decisions and keep your shop organized.", language),
                    color = muted,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    maxLines = 2
                )
                Button(
                    onClick = onNext,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = teal),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(tr("NEXT", language), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}

@Composable
private fun Dashboard(ps: MutableList<StockProduct>, tx: MutableList<StockTransaction>, capital: Long, budget: Long,
                      changeCapital: (Long) -> Unit, changeBudget: (Long) -> Unit, language: String, changeLanguage: (String) -> Unit,
                      shopName: String, changeShopName: (String) -> Unit, defaultMinimum: Int, changeDefaultMinimum: (Int) -> Unit,
                      sessionToken: String, accountEmail: String, syncStatus: String, apiBaseUrl: String,
                      saveApiBaseUrl: (String) -> Unit,
                      onSession: (String, String, String, Boolean) -> Unit, syncNow: () -> Unit,
                      showWelcome: Boolean, onWelcomeNext: () -> Unit, onWelcomeBack: () -> Unit,
                      exportReport: (String, String) -> Unit, save: () -> Unit) {
    val tab = remember { mutableStateOf("All") }
    val navPage = remember { mutableStateOf("Home") }
    val pageHistory = remember { mutableStateListOf<String>() }
    fun navigateToPage(destination: String) {
        if (navPage.value != destination) {
            pageHistory.add(navPage.value)
            navPage.value = destination
        }
    }
    fun returnToPreviousPage() {
        if (pageHistory.isNotEmpty()) {
            navPage.value = pageHistory.removeAt(pageHistory.lastIndex)
        }
    }
    val add = remember { mutableStateOf(false) }
    val capDialog = remember { mutableStateOf(false) }
    val budgetDialog = remember { mutableStateOf(false) }
    val expDialog = remember { mutableStateOf(false) }
    val saleProduct = remember { mutableStateOf<StockProduct?>(null) }
    val restock = remember { mutableStateOf<StockProduct?>(null) }
    val writeOff = remember { mutableStateOf<StockProduct?>(null) }
    val editProduct = remember { mutableStateOf<StockProduct?>(null) }
    val statusProduct = remember { mutableStateOf<StockProduct?>(null) }
    val sampleAddedCount = remember { mutableIntStateOf(-1) }
    val defaultMinimumText = remember(defaultMinimum) { mutableStateOf(defaultMinimum.toString()) }
    val productSearch = remember { mutableStateOf("") }
    val mainScroll = rememberScrollState()
    val scrollScope = rememberCoroutineScope()
    val canScrollUp by remember { derivedStateOf { mainScroll.value > 0 } }
    val canScrollDown by remember { derivedStateOf { mainScroll.value < mainScroll.maxValue } }
    val today = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }.timeInMillis
    val sales = tx.filter { it.kind == "sale" }
    val buys = tx.filter { it.kind == "buy" }
    val expenses = tx.filter { it.kind == "expense" }
    val writeOffs = tx.filter { it.kind == "waste" }
    val todaySales = sales.filter { it.time >= today }
    val todayExpenses = expenses.filter { it.time >= today }.sumOf { it.amount }
    val todayPurchases = buys.filter { it.time >= today }.sumOf { it.amount }
    val todayWriteOffLoss = writeOffs.filter { it.time >= today }.sumOf { it.amount }
    val todayRevenue = todaySales.sumOf { it.amount }
    val todayProfit = todayRevenue - todaySales.sumOf { it.cost } - todayExpenses - todayWriteOffLoss
    val allProfit = sales.sumOf { it.amount - it.cost } - expenses.sumOf { it.amount } - writeOffs.sumOf { it.amount }
    val stockValue = ps.sumOf { it.quantity.toLong() * it.unitCost }
    val cash = capital + sales.sumOf { it.amount } - buys.sumOf { it.amount } - expenses.sumOf { it.amount }
    val totalValue = cash + stockValue
    val expired = ps.filter { it.quantity > 0 && (expiryDays(it.expiry) ?: 999) < 0 }
    val activeProducts = ps.filter { it.active && (expiryDays(it.expiry) ?: 999) >= 0 }
    val inactiveProducts = ps.filter { !it.active || (expiryDays(it.expiry) ?: 999) < 0 }
    val sellableProducts = activeProducts.filter { it.quantity > 0 }
    val low = sellableProducts.filter { it.quantity <= it.minimum }
    val expiring = activeProducts.filter { (expiryDays(it.expiry) ?: 999) in 0..30 }
    val outOfStock = activeProducts.filter { it.quantity == 0 }
    val dueSoon = activeProducts.filter { it.quantity > 0 && (expiryDays(it.expiry) ?: 999) in 0..7 }
    val fresh = activeProducts.filter { it.stockedAt > 0 && System.currentTimeMillis() - it.stockedAt < 604800000 }
    val shown = when (tab.value) {
        "Available" -> sellableProducts.filter { it.quantity > 0 }
        "Stockout" -> activeProducts.filter { it.quantity == 0 }
        "Restock" -> low
        "New stock" -> fresh
        "Expiring" -> expiring
        "Inactive" -> inactiveProducts
        else -> activeProducts
    }
    val searchedProducts = shown.filter {
        val query = productSearch.value.trim()
        query.isBlank() || it.name.contains(query, ignoreCase = true) ||
                displayProductName(it.name, language).contains(query, ignoreCase = true)
    }
    if (showWelcome) {
        WelcomeScreen(shopName, language, onWelcomeNext)
    } else if (sessionToken.isBlank()) {
        BackHandler(enabled = true) { onWelcomeBack() }
        Surface(Modifier.fillMaxSize(), color = pale) {
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(onClick = onWelcomeBack) {
                    PageArrowIcon(back = true, color = teal)
                }
                Text("OWNER ACCOUNT", color = brandNavy, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Create an account or sign in before entering SmartStock Rwanda.", color = muted, fontSize = 13.sp)
                DatabaseAccountPanel(sessionToken, accountEmail, shopName, syncStatus, apiBaseUrl, saveApiBaseUrl, onSession, syncNow)
            }
        }
    } else {
        fun handleBackNavigation() {
            when {
                add.value -> add.value = false
                editProduct.value != null -> editProduct.value = null
                restock.value != null -> restock.value = null
                saleProduct.value != null -> saleProduct.value = null
                writeOff.value != null -> writeOff.value = null
                statusProduct.value != null -> statusProduct.value = null
                capDialog.value -> capDialog.value = false
                budgetDialog.value -> budgetDialog.value = false
                expDialog.value -> expDialog.value = false
                pageHistory.isNotEmpty() -> {
                    returnToPreviousPage()
                    scrollScope.launch { mainScroll.animateScrollTo(0) }
                }
            }
        }
        val hasOpenDialog = add.value || editProduct.value != null || restock.value != null ||
                saleProduct.value != null || writeOff.value != null || statusProduct.value != null ||
                capDialog.value || budgetDialog.value || expDialog.value
        BackHandler(enabled = hasOpenDialog || pageHistory.isNotEmpty()) {
            handleBackNavigation()
        }
        Surface(Modifier.fillMaxSize(), color = pale) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().background(brandNavy).padding(horizontal = 18.dp, vertical = 10.dp)) {
                    val pageOrder = listOf("Home", "Inventory", "Predictions", "Reports", "More")
                    val currentPageIndex = pageOrder.indexOf(navPage.value).coerceAtLeast(0)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { handleBackNavigation() },
                            enabled = pageHistory.isNotEmpty()
                        ) {
                            PageArrowIcon(back = true, color = if (currentPageIndex > 0) Color(0xFFB8C9DF) else Color(0xFF60758F))
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(
                            onClick = {
                                if (currentPageIndex < pageOrder.lastIndex) navigateToPage(pageOrder[currentPageIndex + 1])
                                scrollScope.launch { mainScroll.animateScrollTo(0) }
                            },
                            enabled = currentPageIndex < pageOrder.lastIndex
                        ) {
                            PageArrowIcon(back = false, color = if (currentPageIndex < pageOrder.lastIndex) Color(0xFFB8C9DF) else Color(0xFF60758F))
                        }
                    }
                    Text("SMARTSTOCK RWANDA", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    if (shopName.isNotBlank()) Text(shopName, color = Color(0xFFB8C9DF), fontSize = 10.sp)
                    Text(tr(when (navPage.value) { "Home" -> "Shop overview"; "Inventory" -> "Products and stock"; "Reports" -> "Business reports"; "Predictions" -> "Stock predictions"; else -> "Business tools" }, language),
                        color = Color(0xFFE6F0FF), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Box(Modifier.weight(1f)) {
                    Column(Modifier.fillMaxSize().verticalScroll(mainScroll).padding(horizontal = 18.dp, vertical = 14.dp).padding(bottom = 76.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                        if (navPage.value == "Home") {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(tr("OVERVIEW", language), color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text(tr("Today", language), color = teal, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                                Tile(tr("TOTAL PRODUCTS", language), ps.size.toString(), Color(0xFFEAF0FA), Modifier.fillMaxWidth())
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFE8F1FF)).padding(13.dp)) {
                                    Text(tr("STOCK VALUE AT COST", language), color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text("RWF " + money(stockValue), color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                    Text(tr("Current quantity multiplied by buying cost", language), color = muted, fontSize = 10.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Tile(tr("LOW STOCK", language), low.size.toString(), orange, Modifier.weight(1f)) {
                                        tab.value = "Restock"; navigateToPage("Inventory")
                                    }
                                    Tile(tr("EXPIRED ITEMS", language), expired.size.toString(), red, Modifier.weight(1f)) {
                                        tab.value = "Inactive"; navigateToPage("Inventory")
                                    }
                                }
                                Tile(tr("EXPIRING WITHIN 7 DAYS", language), dueSoon.size.toString(), Color(0xFFFFF4D8), Modifier.fillMaxWidth()) {
                                    tab.value = "Expiring"; navigateToPage("Inventory")
                                }
                                Text(tr("Available products", language) + ": ${sellableProducts.size} · " +
                                        tr("Available units", language) + ": ${sellableProducts.sumOf { it.quantity }}",
                                    color = muted, fontSize = 10.sp)
                            }

                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(tr("DAILY INCOME · PROFIT & LOSS", language), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date()), color = muted, fontSize = 10.sp)
                                Line(tr("Sales income today", language), todayRevenue)
                                Line(tr("Profit / loss today", language), todayProfit, true)
                                Text(tr("Profit is calculated after cost of sold goods, recorded expenses and write-offs.", language), color = muted, fontSize = 9.sp)
                                if (expired.isNotEmpty()) {
                                    HorizontalDivider(color = pale)
                                    Text(tr("EXPIRED PRODUCTS AND ESTIMATED LOSS", language), color = Color(0xFFAC3931), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    expired.sortedBy { it.name }.forEach { item ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text("${displayProductName(item.name, language)} · ${item.quantity} ${displayUnit(item.unit, language)}", color = ink, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                            Text("RWF ${money(item.quantity.toLong() * item.unitCost)}", color = Color(0xFFAC3931), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text(tr("Estimated expired-stock loss. Write off the product in Inventory to record it in profit and loss.", language), color = muted, fontSize = 9.sp)
                                }
                            }

                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(tr("EXPIRY WATCH", language), color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                        Text(tr("Review products before they expire.", language), color = muted, fontSize = 10.sp)
                                    }
                                    TextButton(onClick = { tab.value = "Expiring"; navigateToPage("Inventory") }) {
                                        Text(tr("See all", language), color = teal, fontSize = 10.sp)
                                    }
                                }
                                val expiryWatch = (dueSoon + expired).distinctBy { it.id }.sortedBy { expiryDays(it.expiry) ?: 999 }.take(5)
                                if (expiryWatch.isEmpty()) {
                                    Text(tr("No expired or near-expiry products need attention.", language), color = teal, fontSize = 10.sp)
                                } else {
                                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFFAEE)).padding(10.dp)) {
                                        expiryWatch.forEachIndexed { index, item ->
                                            val days = expiryDays(item.expiry) ?: 0
                                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                                                    Text("📦", fontSize = 19.sp)
                                                }
                                                Spacer(Modifier.width(9.dp))
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(displayProductName(item.name, language), color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                    Text("${item.quantity} ${displayUnit(item.unit, language)} · ${tr("Expires", language)} ${item.expiry}", color = muted, fontSize = 9.sp)
                                                }
                                                Text(
                                                    if (days < 0) tr("Expired", language) else if (days == 0) tr("Today", language) else "$days ${tr("days", language)}",
                                                    color = if (days < 0 || days <= 3) Color(0xFFAC3931) else Color(0xFF9B6426),
                                                    fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (days < 0) red else orange).padding(horizontal = 8.dp, vertical = 5.dp)
                                                )
                                            }
                                            if (index != expiryWatch.lastIndex) HorizontalDivider(color = Color(0xFFECE6D7))
                                        }
                                    }
                                }
                            }

                            StockMovementPanel(tx, language)

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { add.value = true }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = teal)) {
                                    Text("+ " + tr("Stock in / Add product", language), fontSize = 11.sp)
                                }
                                OutlinedButton(onClick = { navigateToPage("Inventory"); tab.value = "All" }, modifier = Modifier.weight(1f)) {
                                    Text("− " + tr("Stock out / Sell", language), fontSize = 11.sp)
                                }
                            }

                            DashboardPredictionRecommendations(tx, ps, budget, language)
                        }
                        if (navPage.value == "Reports") {
                            ReportPanel(tx, ps, capital, language, exportReport)
                            TodaySalesClosing(todaySales, ps, language)
                            MarketForecast(tx, ps, language)
                        }
                        if (navPage.value == "Predictions") PredictionPanel(tx, ps, language)
                        if (navPage.value == "Inventory") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("Products", language), color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                                Button(onClick = { add.value = true }, colors = ButtonDefaults.buttonColors(containerColor = teal)) { Text("+ " + tr("Add product", language)) }
                            }
                            OutlinedTextField(
                                value = productSearch.value,
                                onValueChange = { productSearch.value = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text(tr("Search products in stock", language)) },
                                placeholder = { Text(tr("Enter product name", language)) },
                                shape = RoundedCornerShape(12.dp)
                            )
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf("All","Available","Stockout","Restock","New stock","Expiring","Inactive").forEach { f ->
                                    TextButton(onClick = { tab.value = f }, modifier = Modifier.clip(RoundedCornerShape(25.dp)).background(if (tab.value == f) teal else Color.White),
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp)) { Text(tr(f, language), color = if (tab.value == f) Color.White else muted, fontSize = 10.sp) }
                                }
                            }
                            if (tab.value == "Stockout") StockoutLedger(ps, tx, language)
                            if (searchedProducts.isEmpty()) Text(
                                when {
                                    ps.isEmpty() -> "Add a product to begin tracking inventory."
                                    productSearch.value.isNotBlank() -> "No matching stock product found."
                                    else -> "No products in this view."
                                },
                                color = muted, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(16.dp))
                            InventoryProductsTable(
                                searchedProducts, tx, language,
                                onSell = { saleProduct.value = it },
                                onRestock = { restock.value = it },
                                onEdit = { editProduct.value = it },
                                onToggleActive = { statusProduct.value = it }
                            )
                            if (expired.isNotEmpty()) {
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(red).padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(tr("EXPIRED STOCK · write off to remove from inventory", language), color = Color(0xFFAC3931), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    expired.forEach { item ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(item.name + " · " + item.quantity + " " + item.unit + " · " + tr("loss", language) + " RWF " + money(item.quantity.toLong() * item.unitCost),
                                                color = ink, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                            TextButton(onClick = { writeOff.value = item }) { Text(tr("Write off", language), color = Color(0xFFAC3931), fontSize = 10.sp) }
                                        }
                                    }
                                }
                            }
                            val inventoryTransactions = tx.filter { it.kind in setOf("sale", "buy", "stockout", "waste", "adjust", "edit", "deactivate", "reactivate") }.sortedByDescending { it.time }
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(tr("INVENTORY TRANSACTION HISTORY", language) + " · " + inventoryTransactions.size, color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(tr("Product additions, stock in, sales, stockout, adjustments and write-offs.", language), color = muted, fontSize = 10.sp)
                                if (inventoryTransactions.isEmpty()) Text(tr("No inventory transactions recorded yet.", language), color = muted, fontSize = 10.sp)
                                inventoryTransactions.forEach { ActivityRow(it, language) }
                            }
                        }
                        if (navPage.value == "More") {
                            DatabaseAccountPanel(sessionToken, accountEmail, shopName, syncStatus, apiBaseUrl, saveApiBaseUrl, onSession, syncNow)
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(tr("BUSINESS SETTINGS", language), color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                OutlinedTextField(shopName, { changeShopName(it.take(40)) }, label = { Text(tr("Shop name", language)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Text(tr("This name appears in the fixed app header.", language), color = muted, fontSize = 10.sp)
                                Digits(tr("Default minimum stock for new products", language), defaultMinimumText.value) { value ->
                                    defaultMinimumText.value = value
                                    value.toIntOrNull()?.takeIf { it >= 0 }?.let(changeDefaultMinimum)
                                }
                                Text(tr("Each product can still use its own minimum in Edit details.", language), color = muted, fontSize = 10.sp)
                                HorizontalDivider(color = Color(0xFFEAF0ED))
                                Text(tr("Starting capital", language) + " · RWF " + money(capital), color = ink, fontWeight = FontWeight.Bold)
                                Button(onClick = { capDialog.value = true }, colors = ButtonDefaults.buttonColors(containerColor = teal)) { Text(tr("Update starting capital", language)) }
                                HorizontalDivider(color = Color(0xFFEAF0ED))
                                Text(tr("Purchasing budget", language) + " · RWF " + money(budget), color = ink, fontWeight = FontWeight.Bold)
                                Button(onClick = { budgetDialog.value = true }, colors = ButtonDefaults.buttonColors(containerColor = teal)) { Text(tr("Update purchasing budget", language)) }
                                HorizontalDivider(color = Color(0xFFEAF0ED))
                                Button(onClick = { expDialog.value = true }, colors = ButtonDefaults.buttonColors(containerColor = teal)) { Text("＋ " + tr("Record operating expense", language)) }
                                HorizontalDivider(color = Color(0xFFEAF0ED))
                                Text(tr("APP LANGUAGE", language), color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf("English", "Kinyarwanda", "Français").forEach { option ->
                                        FilterChip(selected = language == (if (option == "Français") "French" else option),
                                            onClick = { changeLanguage(if (option == "Français") "French" else option) },
                                            label = { Text(tr(if (option == "Français") "French" else option, language), fontSize = 10.sp) })
                                    }
                                }
                                HorizontalDivider(color = Color(0xFFEAF0ED))
                                Text(tr("SAMPLE INVENTORY", language), color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text(tr("Practice data changes inventory valuation but does not add sales or purchase transactions. Use for testing.", language), color = muted, fontSize = 10.sp)
                                Button(onClick = { sampleAddedCount.intValue = addSampleInventory(ps, tx); save() },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF477B70))) { Text(tr("Add sample products", language)) }
                                if (sampleAddedCount.intValue >= 0) Text(
                                    if (sampleAddedCount.intValue == 0) tr("Sample products already exist.", language)
                                    else sampleAddedCount.intValue.toString() + " " + tr("sample products added.", language), color = teal, fontSize = 11.sp)
                            }
                        }
                    }
                    Column(Modifier.align(Alignment.BottomEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (canScrollUp) SmallFloatingActionButton(
                            onClick = { scrollScope.launch { mainScroll.animateScrollTo(0) } },
                            modifier = Modifier.semantics { contentDescription = tr("Go to top", language) },
                            containerColor = Color.White, contentColor = teal
                        ) {
                            ArrowIcon(up = true, color = teal)
                        }
                        if (canScrollDown) SmallFloatingActionButton(
                            onClick = { scrollScope.launch { mainScroll.animateScrollTo(mainScroll.maxValue) } },
                            modifier = Modifier.semantics { contentDescription = tr("Go to bottom", language) },
                            containerColor = teal, contentColor = Color.White
                        ) {
                            ArrowIcon(up = false, color = Color.White)
                        }
                    }
                }
                NavigationBar(containerColor = brandNavy) {
                    listOf("Home" to "⌂", "Inventory" to "▦", "Predictions" to "↗", "Reports" to "▤", "More" to "•••").forEach { item ->
                        NavigationBarItem(
                            selected = navPage.value == item.first,
                            onClick = {
                                navigateToPage(item.first)
                                scrollScope.launch { mainScroll.scrollTo(0) }
                            },
                            icon = { Text(item.second, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
                            label = { Text(tr(item.first, language), fontSize = if (item.first == "Predictions") 8.sp else 10.sp, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.White, selectedTextColor = Color.White,
                                unselectedIconColor = Color(0xFFBAC8D8), unselectedTextColor = Color(0xFFBAC8D8), indicatorColor = Color(0xFF31527D))
                        )
                    }
                }
            }
        }
    }
    if (add.value) ProductDialog(null, ps, language, defaultMinimum, { add.value = false }) { p ->
        ps.add(p.copy(stockedAt = if (p.quantity > 0) System.currentTimeMillis() else 0, updatedAt = System.currentTimeMillis()))
        if (p.quantity > 0) tx.add(StockTransaction("buy", p.name, p.quantity, p.quantity.toLong() * p.unitCost, 0, System.currentTimeMillis(), p.id, p.unit))
        else tx.add(StockTransaction("stockout", p.name, 0, 0, 0, System.currentTimeMillis(), p.id, p.unit))
        save()
        add.value = false
        if (sessionToken.isNotBlank()) syncNow()
    }
    editProduct.value?.let { initial -> ProductDialog(initial, ps, language, defaultMinimum, { editProduct.value = null }) { updated ->
        val i = ps.indexOfFirst { it.id == initial.id }
        if (i >= 0) {
            val old = ps[i]
            val difference = updated.quantity - old.quantity
            ps[i] = updated.copy(id = old.id, active = old.active && (expiryDays(updated.expiry) ?: 999) >= 0,
                stockedAt = if (difference > 0) System.currentTimeMillis() else old.stockedAt, updatedAt = System.currentTimeMillis())
            if (difference != 0) tx.add(StockTransaction("adjust", updated.name, difference,
                kotlin.math.abs(difference.toLong()) * updated.unitCost, 0, System.currentTimeMillis(), old.id, updated.unit))
            if (old.quantity > 0 && updated.quantity == 0)
                tx.add(StockTransaction("stockout", updated.name, 0, 0, 0, System.currentTimeMillis(), old.id, updated.unit))
            tx.add(StockTransaction("edit", updated.name, 0, 0, old.unitCost, System.currentTimeMillis(), old.id, updated.unit))
            save()
        }
        editProduct.value = null
        if (sessionToken.isNotBlank()) syncNow()
    } }
    if (capDialog.value) NumberDialog(tr("Starting capital", language), language, capital, { capDialog.value = false }) { changeCapital(it); capDialog.value = false }
    if (budgetDialog.value) NumberDialog(tr("Purchasing budget", language), language, budget, { budgetDialog.value = false }) { changeBudget(it); budgetDialog.value = false }
    restock.value?.let { p -> RestockDialog(p, language, { restock.value = null }) { qty, cost ->
        val i = ps.indexOfFirst { it.id == p.id }
        if (i >= 0) {
            val old = ps[i]; val q = old.quantity + qty
            val avg = (old.quantity.toLong() * old.unitCost + qty.toLong() * cost) / q
            ps[i] = old.copy(quantity = q, unitCost = avg, stockedAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis())
            tx.add(StockTransaction("buy", old.name, qty, qty.toLong() * cost, 0, System.currentTimeMillis(), old.id, old.unit)); save()
        }
        restock.value = null
    } }
    saleProduct.value?.let { p -> SaleDialog(p, language, { saleProduct.value = null }) { quantity, unitPrice ->
        val i = ps.indexOfFirst { it.id == p.id }
        if (i >= 0 && quantity in 1..ps[i].quantity && ps[i].active && (expiryDays(ps[i].expiry) ?: 0) >= 0) {
            val current = ps[i]
            ps[i] = current.copy(quantity = current.quantity - quantity, updatedAt = System.currentTimeMillis())
            tx.add(StockTransaction("sale", current.name, quantity, quantity.toLong() * unitPrice,
                quantity.toLong() * current.unitCost, System.currentTimeMillis(), current.id, current.unit))
            if (current.quantity > 0 && current.quantity == quantity)
                tx.add(StockTransaction("stockout", current.name, 0, 0, 0, System.currentTimeMillis(), current.id, current.unit))
            save()
        }
        saleProduct.value = null
    } }
    writeOff.value?.let { p -> WriteOffDialog(p, language, { writeOff.value = null }) { quantity ->
        val i = ps.indexOfFirst { it.id == p.id }
        if (i >= 0) {
            val old = ps[i]
            val writtenOff = quantity.coerceAtMost(old.quantity)
            ps[i] = old.copy(quantity = old.quantity - writtenOff, updatedAt = System.currentTimeMillis())
            tx.add(StockTransaction("waste", old.name, writtenOff, writtenOff.toLong() * old.unitCost, 0, System.currentTimeMillis(), old.id, old.unit))
            save()
        }
        writeOff.value = null
    } }
    statusProduct.value?.let { p -> ProductStatusDialog(p, language, { statusProduct.value = null }) {
        val i = ps.indexOfFirst { it.id == p.id }
        if (i >= 0) {
            val old = ps[i]
            val canReactivate = (expiryDays(old.expiry) ?: 999) >= 0
            val newActive = old.active.not() && canReactivate
            ps[i] = old.copy(active = newActive, updatedAt = System.currentTimeMillis())
            tx.add(StockTransaction(if (newActive) "reactivate" else "deactivate", old.name, 0, 0, 0, System.currentTimeMillis(), old.id, old.unit))
            save()
        }
        statusProduct.value = null
    } }
    if (expDialog.value) ExpenseDialog(language, { expDialog.value = false }) { label, amount ->
        tx.add(StockTransaction("expense", label, 0, amount, 0, System.currentTimeMillis())); save(); expDialog.value = false
    }
}

@Composable
private fun TodaySalesClosing(todaySales: List<StockTransaction>, products: List<StockProduct>, language: String) {
    val soldByKey = todaySales.groupBy { if (it.productId.isNotBlank()) it.productId else "legacy:" + it.name }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("TODAY'S SALES & CLOSING STOCK", language), color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(tr("Recorded sales today · live stock balance as of now", language), color = muted, fontSize = 10.sp)
        if (todaySales.isEmpty()) Text(tr("No sales recorded today yet. Sales entered with Record sale will appear here.", language), color = muted, fontSize = 11.sp)
        products.sortedBy { it.name.lowercase(Locale.getDefault()) }.forEach { product ->
            val key = product.id
            val matching = soldByKey[key] ?: soldByKey["legacy:" + product.name].orEmpty()
            val units = matching.sumOf { it.qty }
            val revenue = matching.sumOf { it.amount }
            val cogs = matching.sumOf { it.cost }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pale).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(displayProductName(product.name, language), color = ink, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text(tr(if (!product.active) "INACTIVE" else if (product.quantity == 0) "STOCKOUT" else "IN STOCK", language),
                        color = if (!product.active || product.quantity == 0) Color(0xFFAC3931) else teal,
                        fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Text(tr("Sold today", language) + ": " + units + " " + displayUnit(product.unit, language) + " · " + tr("sales", language) + " RWF " + money(revenue) + " · " + tr("gross profit", language) + " RWF " + money(revenue - cogs),
                    color = if (revenue - cogs < 0 && units > 0) Color(0xFFAC3931) else muted, fontSize = 10.sp)
                Text(tr("Closing stock now", language) + ": " + product.quantity + " " + displayUnit(product.unit, language) + " · " + tr("at cost", language) + " RWF " + money(product.quantity.toLong() * product.unitCost),
                    color = ink, fontSize = 10.sp)
            }
        }
        if (products.isEmpty()) Text(tr("Add products to see the closing stock list.", language), color = muted, fontSize = 11.sp)
        Text(tr("For a trustworthy close, count physical stock and record any difference in Edit details. This snapshot is based on entries made in the app.", language),
            color = muted, fontSize = 9.sp)
    }
}

@Composable
private fun StockStatusPie(products: List<StockProduct>, language: String) {
    val active = products.filter { it.active }
    val slices = listOf(
        tr("Available", language) to active.count { it.quantity > it.minimum && (expiryDays(it.expiry) ?: 999) >= 0 },
        tr("Low stock", language) to active.count { it.quantity in 1..it.minimum && (expiryDays(it.expiry) ?: 999) >= 0 },
        tr("Out of stock", language) to active.count { it.quantity == 0 },
        tr("Expired", language) to active.count { it.quantity > 0 && (expiryDays(it.expiry) ?: 999) < 0 }
    )
    val colors = listOf(teal, Color(0xFFE6A544), Color(0xFF6386B8), Color(0xFFCA655D))
    val total = slices.sumOf { it.second }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(tr("LIVE PRODUCT MIX", language), color = ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text(tr("Share of active product types by stock status", language), color = muted, fontSize = 10.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Canvas(Modifier.size(112.dp)) {
                if (total == 0) {
                    drawArc(Color(0xFFEAF0ED), -90f, 360f, useCenter = true)
                } else {
                    var angle = -90f
                    slices.forEachIndexed { index, slice ->
                        if (slice.second > 0) {
                            val sweep = 360f * slice.second / total
                            drawArc(colors[index], angle, sweep, useCenter = true)
                            angle += sweep
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                slices.forEachIndexed { index, slice ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(colors[index]))
                        Text(slice.first + " · " + slice.second, color = ink, fontSize = 10.sp)
                    }
                }
            }
        }
        if (total == 0) Text(tr("Add active products to see this chart.", language), color = muted, fontSize = 10.sp)
    }
}

@Composable
private fun ReportPanel(tx: List<StockTransaction>, products: List<StockProduct>, capital: Long, language: String, export: (String, String) -> Unit) {
    val period = remember { mutableStateOf("DAY") }
    val anchor = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val from = reportStart(period.value, anchor.longValue)
    val until = reportEnd(period.value, from)
    val records = tx.filter { it.time >= from && it.time < until }.sortedByDescending { it.time }
    val sales = records.filter { it.kind == "sale" }
    val revenue = sales.sumOf { it.amount }
    val cogs = sales.sumOf { it.cost }
    val expenses = records.filter { it.kind == "expense" }.sumOf { it.amount }
    val purchases = records.filter { it.kind == "buy" }.sumOf { it.amount }
    val waste = records.filter { it.kind == "waste" }.sumOf { it.amount }
    val writeOffGroups = records.filter { it.kind == "waste" }.groupBy { it.productId.ifBlank { it.name } }
    val netProfit = revenue - cogs - expenses - waste
    val cashFlow = revenue - purchases - expenses
    val currentStockValue = products.sumOf { it.quantity.toLong() * it.unitCost }
    val liveCash = capital + tx.filter { it.kind == "sale" }.sumOf { it.amount } -
            tx.filter { it.kind == "buy" || it.kind == "expense" }.sumOf { it.amount }
    val liveBusinessValue = liveCash + currentStockValue
    val periodLabel = reportLabel(period.value, from)
    val saveCsv = {
        val name = "SmartStock_" + period.value.lowercase(Locale.US) + "_" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(from)) + ".csv"
        export(name, buildReportCsv(period.value, from, tx, products, capital, language))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("BUSINESS REPORTS", language), color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(tr("Choose a day, month or year. Export saves a CSV file you can open in a spreadsheet.", language), color = muted, fontSize = 10.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("DAY", "MONTH", "YEAR").forEach { option ->
                TextButton(onClick = { period.value = option },
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (period.value == option) teal else pale),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 3.dp)) {
                    Text(tr(option, language), color = if (period.value == option) Color.White else muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { anchor.longValue = shiftReportPeriod(period.value, anchor.longValue, -1) }) { Text("‹ " + tr("Previous", language), color = teal) }
            Text(periodLabel, color = ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { anchor.longValue = shiftReportPeriod(period.value, anchor.longValue, 1) }) { Text(tr("Next", language) + " ›", color = teal) }
        }
        Button(onClick = saveCsv, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = teal)) {
            Text(tr("Save this report as CSV", language))
        }
        Text(tr("Choose a folder and tap Save to finish exporting the CSV report.", language), color = muted, fontSize = 9.sp)
        Line(tr("Recorded sales", language), revenue)
        Line(tr("Cost of goods sold", language), -cogs)
        Line(tr("Gross profit", language), revenue - cogs, true)
        Line(tr("Operating expenses", language), -expenses)
        Line(tr("Expired / damaged stock loss", language), -waste)
        if (writeOffGroups.isNotEmpty()) {
            Text(tr("Write-off loss by product", language), color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            writeOffGroups.values.forEach { itemRecords ->
                val first = itemRecords.first()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(displayProductName(first.name, language), color = ink, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Text("RWF ${money(itemRecords.sumOf { it.amount })}", color = Color(0xFFAC3931), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Line(tr("Net profit / loss", language), netProfit, true)
        Line(tr("Purchases (cash out)", language), -purchases)
        Line(tr("Net cash movement", language), cashFlow, true)
        Text(tr("STOCK MOVEMENT BY UNIT", language), color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        val movementsByUnit = records.filter { it.kind == "buy" || it.kind == "sale" || it.kind == "waste" }
            .groupBy { it.unit }
        if (movementsByUnit.isEmpty()) Text(tr("No stock movement recorded in this period.", language), color = muted, fontSize = 10.sp)
        movementsByUnit.toSortedMap().forEach { (unit, movement) ->
            val received = movement.filter { it.kind == "buy" }.sumOf { it.qty }
            val sold = movement.filter { it.kind == "sale" }.sumOf { it.qty }
            val writtenOff = movement.filter { it.kind == "waste" }.sumOf { it.qty }
            Text(displayUnit(unit, language) + ": " + received + " " + tr("Received", language) + " · " + sold + " " + tr("Sold", language) + " · " + writtenOff + " " + tr("Written off", language),
                color = ink, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
            val maxMovement = maxOf(received, sold, writtenOff, 1)
            MovementBar(tr("Received", language), received, maxMovement, teal)
            MovementBar(tr("Sold", language), sold, maxMovement, Color(0xFF4E82CC))
            MovementBar(tr("Written off", language), writtenOff, maxMovement, Color(0xFFCA655D))
        }
        Text(tr("Report records:", language) + " " + records.size + " · " + tr("Quantities are grouped by unit. Based on entries recorded in this app.", language), color = muted, fontSize = 10.sp)
        if (period.value != "DAY") {
            Text(if (period.value == "YEAR") "MONTHLY BREAKDOWN" else "DAILY BREAKDOWN", color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            reportBuckets(period.value, from).forEach { bucket ->
                val bucketEnd = reportEnd(if (period.value == "YEAR") "MONTH" else "DAY", bucket)
                val group = records.filter { it.time >= bucket && it.time < bucketEnd }
                val groupSales = group.filter { it.kind == "sale" }
                val groupRevenue = groupSales.sumOf { it.amount }
                val groupProfit = groupRevenue - groupSales.sumOf { it.cost } - group.filter { it.kind == "expense" }.sumOf { it.amount } - group.filter { it.kind == "waste" }.sumOf { it.amount }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(bucketLabel(period.value, bucket), color = ink, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Text(tr("Sales", language) + " " + money(groupRevenue) + " · " + tr("P/L", language) + " " + money(groupProfit), color = if (groupProfit < 0) Color(0xFFAC3931) else muted, fontSize = 9.sp)
                }
            }
        }
        Text(tr("ACTIVITY IN THIS PERIOD", language), color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        if (records.isEmpty()) Text(tr("No sales, purchases or expenses recorded for this period.", language), color = muted, fontSize = 11.sp)
        else records.forEach { ActivityRow(it, language) }
        HorizontalDivider(color = Color(0xFFEAF0ED))
        Text(tr("LIVE STOCK SNAPSHOT · today", language), color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(products.size.toString() + " products · stock at cost RWF " + money(currentStockValue) +
                " · " + products.count { it.quantity <= it.minimum } + " need restock", color = ink, fontSize = 11.sp)
        Text(tr("Starting capital", language) + " RWF " + money(capital) + " · " + tr("Current business value", language) + " RWF " + money(liveBusinessValue) +
                " · change RWF " + money(liveBusinessValue - capital), color = ink, fontSize = 10.sp)
        Text(tr("This is today’s stock/capital snapshot, not a historical position for the selected report period.", language), color = muted, fontSize = 9.sp)
        StockStatusPie(products, language)
    }
}

@Composable
private fun MovementBar(label: String, amount: Int, maximum: Int, color: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = muted, fontSize = 10.sp, modifier = Modifier.width(72.dp))
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(8.dp)).background(pale)) {
            Box(Modifier.fillMaxWidth(if (maximum <= 0) 0f else (amount.toFloat() / maximum).coerceIn(0f, 1f))
                .fillMaxHeight().background(color))
        }
        Text(amount.toString(), color = ink, fontWeight = FontWeight.Bold, fontSize = 10.sp, modifier = Modifier.width(24.dp))
    }
}

private fun reportStart(period: String, time: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = time }
    when (period) {
        "YEAR" -> { c.set(Calendar.MONTH, Calendar.JANUARY); c.set(Calendar.DAY_OF_MONTH, 1) }
        "MONTH" -> c.set(Calendar.DAY_OF_MONTH, 1)
    }
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun reportEnd(period: String, start: Long): Long =
    Calendar.getInstance().apply {
        timeInMillis = start
        add(Calendar.DAY_OF_MONTH, if (period == "DAY") 1 else 0)
        if (period == "MONTH") add(Calendar.MONTH, 1)
        if (period == "YEAR") add(Calendar.YEAR, 1)
    }.timeInMillis

private fun shiftReportPeriod(period: String, time: Long, delta: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = time
        when (period) {
            "YEAR" -> add(Calendar.YEAR, delta)
            "MONTH" -> add(Calendar.MONTH, delta)
            else -> add(Calendar.DAY_OF_MONTH, delta)
        }
    }.timeInMillis

private fun reportLabel(period: String, start: Long): String = when (period) {
    "YEAR" -> SimpleDateFormat("yyyy", Locale.getDefault()).format(Date(start))
    "MONTH" -> SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(start))
    else -> SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date(start))
}

private fun reportBuckets(period: String, start: Long): List<Long> {
    val c = Calendar.getInstance().apply { timeInMillis = start }
    val count = if (period == "YEAR") 12 else c.getActualMaximum(Calendar.DAY_OF_MONTH)
    return (0 until count).map { offset ->
        Calendar.getInstance().apply {
            timeInMillis = start
            if (period == "YEAR") { set(Calendar.MONTH, offset); set(Calendar.DAY_OF_MONTH, 1) }
            else set(Calendar.DAY_OF_MONTH, offset + 1)
        }.timeInMillis
    }
}

private fun bucketLabel(reportPeriod: String, start: Long): String =
    SimpleDateFormat(if (reportPeriod == "YEAR") "MMMM" else "EEE d", Locale.getDefault()).format(Date(start))

private fun csv(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

private fun buildReportCsv(period: String, start: Long, allTx: List<StockTransaction>, products: List<StockProduct>, capital: Long, language: String): String {
    val end = reportEnd(period, start)
    val rows = allTx.filter { it.time >= start && it.time < end }
    val sales = rows.filter { it.kind == "sale" }
    val revenue = sales.sumOf { it.amount }
    val cogs = sales.sumOf { it.cost }
    val expenses = rows.filter { it.kind == "expense" }.sumOf { it.amount }
    val purchases = rows.filter { it.kind == "buy" }.sumOf { it.amount }
    val writeOffs = rows.filter { it.kind == "waste" }.sumOf { it.amount }
    val liveCash = capital + allTx.filter { it.kind == "sale" }.sumOf { it.amount } -
            allTx.filter { it.kind == "buy" || it.kind == "expense" }.sumOf { it.amount }
    val liveStockValue = products.sumOf { it.quantity.toLong() * it.unitCost }
    val out = StringBuilder()
    fun line(vararg cells: String) { out.append(cells.joinToString(",") { csv(it) }).append("\r\n") }
    line(tr("SMARTSTOCK RWANDA - BUSINESS REPORT", language))
    line(tr("Period", language), reportLabel(period, start))
    line(tr("Generated", language), SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date()))
    line(tr("Records included", language), rows.size.toString())
    line("")
    line(tr("FINANCIAL SUMMARY", language))
    line(tr("Sales revenue (RWF)", language), revenue.toString())
    line(tr("Cost of goods sold (RWF)", language), cogs.toString())
    line(tr("Gross profit (RWF)", language), (revenue - cogs).toString())
    line(tr("Operating expenses (RWF)", language), expenses.toString())
    rows.filter { it.kind == "expense" }.groupBy { it.name.substringBefore(" · ") }.toSortedMap()
        .forEach { (category, items) -> line(tr("Expense", language) + ": " + tr(category, language) + " (RWF)", items.sumOf { it.amount }.toString()) }
    line(tr("Expired/damaged stock write-off loss (RWF)", language), writeOffs.toString())
    line(tr("Net profit or loss (RWF)", language), (revenue - cogs - expenses - writeOffs).toString())
    line(tr("Purchases paid (RWF)", language), purchases.toString())
    line(tr("Net cash movement (RWF)", language), (revenue - purchases - expenses).toString())
    line(tr("Item counts received (mixed units)", language), rows.filter { it.kind == "buy" }.sumOf { it.qty }.toString())
    line(tr("Item counts sold (mixed units)", language), sales.sumOf { it.qty }.toString())
    line(tr("Item counts written off (mixed units)", language), rows.filter { it.kind == "waste" }.sumOf { it.qty }.toString())
    line(tr("QUANTITY MOVEMENT BY UNIT", language))
    line(tr("Unit", language), tr("Received", language), tr("Sold", language), tr("Written off", language))
    rows.filter { it.kind == "buy" || it.kind == "sale" || it.kind == "waste" }.groupBy { it.unit }.toSortedMap().forEach { (unit, movement) ->
        line(unit, movement.filter { it.kind == "buy" }.sumOf { it.qty }.toString(),
            movement.filter { it.kind == "sale" }.sumOf { it.qty }.toString(),
            movement.filter { it.kind == "waste" }.sumOf { it.qty }.toString())
    }
    line(tr("Starting capital (RWF)", language), capital.toString())
    line(tr("Current business value today (RWF)", language), (liveCash + liveStockValue).toString())
    line(tr("Change from starting capital today (RWF)", language), (liveCash + liveStockValue - capital).toString())
    line("")
    if (period != "DAY") {
        line(tr(if (period == "YEAR") "MONTHLY BREAKDOWN" else "DAILY BREAKDOWN", language))
        line(tr("Period", language), tr("Sales RWF", language), tr("Cost of goods sold", language) + " RWF", tr("Operating expenses", language) + " RWF", tr("Write-off loss RWF", language), tr("Purchases paid (RWF)", language), tr("Net profit or loss (RWF)", language), tr("Item counts received (mixed units)", language), tr("Item counts sold (mixed units)", language), tr("Item counts written off (mixed units)", language))
        reportBuckets(period, start).forEach { bucket ->
            val bEnd = reportEnd(if (period == "YEAR") "MONTH" else "DAY", bucket)
            val group = rows.filter { it.time >= bucket && it.time < bEnd }
            val s = group.filter { it.kind == "sale" }
            val rev = s.sumOf { it.amount }
            val cost = s.sumOf { it.cost }
            val exp = group.filter { it.kind == "expense" }.sumOf { it.amount }
            val waste = group.filter { it.kind == "waste" }.sumOf { it.amount }
            val buy = group.filter { it.kind == "buy" }.sumOf { it.amount }
            line(bucketLabel(period, bucket), rev.toString(), cost.toString(), exp.toString(), waste.toString(), buy.toString(),
                (rev - cost - exp - waste).toString(), group.filter { it.kind == "buy" }.sumOf { it.qty }.toString(),
                s.sumOf { it.qty }.toString(), group.filter { it.kind == "waste" }.sumOf { it.qty }.toString())
        }
        line("")
    }
    line(tr("ACTIVITY LEDGER", language))
    line(tr("Date and time", language), tr("Type", language), tr("Product or note", language), tr("Quantity", language), tr("Unit", language), tr("Amount RWF", language), tr("Cost of goods RWF", language))
    rows.sortedBy { it.time }.forEach { item ->
        val label = tr(when (item.kind) {
            "sale" -> "Sale"
            "buy" -> "Stock-in purchase"
            "waste" -> "Expired/damaged stock write-off"
            "stockout" -> "Product reached zero stock"
            "adjust" -> "Stock count correction"
            "edit" -> "Product details edited"
            "deactivate" -> "Product deactivated"
            "reactivate" -> "Product reactivated"
            else -> "Operating expense"
        }, language)
        line(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(item.time)),
            label, item.name, item.qty.toString(), displayUnit(item.unit, language), item.amount.toString(), item.cost.toString())
    }
    line("")
    line(tr("CURRENT STOCK SNAPSHOT (generated today; not historical)", language))
    line(tr("Product", language), tr("Quantity", language), tr("Unit", language), tr("Minimum", language), tr("Supplier cost RWF", language), tr("Selling price RWF", language), tr("Observed market price RWF", language), tr("Expected demand next 14 days", language), tr("Supplier", language), tr("Expiry", language), tr("Stock value RWF", language), tr("Status", language))
    products.forEach { p ->
        val status = when {
            !p.active -> "INACTIVE"
            p.quantity == 0 -> "OUT OF STOCK"
            p.expiry.isNotBlank() && (expiryDays(p.expiry) ?: 999) < 0 -> "EXPIRED - HOLD"
            p.quantity <= p.minimum -> "RESTOCK"
            else -> "AVAILABLE"
        }
        line(p.name, p.quantity.toString(), displayUnit(p.unit, language), p.minimum.toString(), p.unitCost.toString(), p.sellingPrice.toString(), p.marketPrice.toString(), p.demand14.toString(),
            p.supplier, p.expiry, (p.quantity.toLong() * p.unitCost).toString(), tr(status, language))
    }
    line(tr("NOTE", language), tr("This report includes only records entered in SmartStock. Profit is sales less cost of sold goods, operating expenses, and write-offs.", language))
    return out.toString()
}


@Composable private fun Tile(label: String, value: String, color: Color, modifier: Modifier, onClick: (() -> Unit)? = null) {
    val actionModifier = if (onClick == null) modifier else modifier.clickable(onClick = onClick)
    Column(actionModifier.height(70.dp).clip(RoundedCornerShape(14.dp)).background(color).padding(9.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = muted, fontSize = 8.sp, fontWeight = FontWeight.Bold); Text(value, color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PageArrowIcon(back: Boolean, color: Color, modifier: Modifier = Modifier.size(26.dp)) {
    Canvas(modifier = modifier) {
        val y = size.height / 2f
        val left = size.width * 0.16f
        val right = size.width * 0.84f
        val start = if (back) right else left
        val end = if (back) left else right
        val stroke = 2.8.dp.toPx()
        drawLine(color, Offset(start, y), Offset(end, y), strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val headX = end
        val direction = if (back) 1f else -1f
        val wingX = headX + direction * size.width * 0.25f
        drawLine(color, Offset(headX, y), Offset(wingX, y - size.height * 0.25f), strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(color, Offset(headX, y), Offset(wingX, y + size.height * 0.25f), strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable
private fun ArrowIcon(up: Boolean, color: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val centerX = size.width / 2f
        val centerY = size.height / 2f
        val shaftTop = if (up) centerY - size.height * 0.28f else centerY - size.height * 0.02f
        val shaftBottom = if (up) centerY + size.height * 0.02f else centerY + size.height * 0.28f
        drawLine(color, Offset(centerX, shaftTop), Offset(centerX, shaftBottom), strokeWidth = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val headY = if (up) shaftTop else shaftBottom
        val wingY = if (up) headY + size.height * 0.18f else headY - size.height * 0.18f
        drawLine(color, Offset(centerX, headY), Offset(centerX - size.width * 0.22f, wingY), strokeWidth = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(color, Offset(centerX, headY), Offset(centerX + size.width * 0.22f, wingY), strokeWidth = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable private fun Line(label: String, amount: Long, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = muted, fontSize = 11.sp, modifier = Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text((if (amount < 0) "−" else "") + "RWF " + money(kotlin.math.abs(amount)), color = if (amount < 0) Color(0xFFAC3931) else ink,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = 11.sp)
    }
}
@Composable
private fun HomeProductsTable(products: List<StockProduct>, tx: List<StockTransaction>, language: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("PRODUCT STOCK SUMMARY", language), color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text("${products.size} ${tr("products", language)}", color = muted, fontSize = 10.sp)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Column {
                Row(Modifier.background(pale).padding(vertical = 8.dp)) {
                    TableCell(tr("Product", language), 130.dp, true)
                    TableCell(tr("Available units", language), 105.dp, true)
                    TableCell(tr("Expiry date", language), 105.dp, true)
                    TableCell(tr("Product status", language), 125.dp, true)
                }
                products.forEach { product ->
                    val days = expiryDays(product.expiry)
                    val status = when {
                        days != null && days < 0 -> "EXPIRED · INACTIVE"
                        !product.active -> "INACTIVE"
                        product.quantity == 0 -> "OUT OF STOCK"
                        product.quantity <= product.minimum -> "LOW STOCK"
                        else -> "AVAILABLE"
                    }
                    val statusColor = when {
                        status.contains("EXPIRED") || status == "OUT OF STOCK" || status == "INACTIVE" -> Color(0xFFAC3931)
                        status == "LOW STOCK" -> Color(0xFF9B6426)
                        else -> teal
                    }
                    Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        TableCell(displayProductName(product.name, language), 130.dp)
                        TableCell("${if (product.active && (days == null || days >= 0)) product.quantity else 0} ${displayUnit(product.unit, language)}", 105.dp)
                        TableCell(product.expiry.ifBlank { "—" }, 105.dp)
                        TableCell(tr(status, language), 125.dp, false, statusColor)
                    }
                    HorizontalDivider(color = pale)
                }
                if (products.isEmpty()) Text(tr("No products available.", language), color = muted, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
            }
        }
    }
}

@Composable
private fun StockMovementPanel(tx: List<StockTransaction>, language: String) {
    val weekStart = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val received = tx.filter { it.kind == "buy" && it.time >= weekStart }.sumOf { it.qty }
    val sold = tx.filter { it.kind == "sale" && it.time >= weekStart }.sumOf { it.qty }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF176B4D)).padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("STOCK MOVEMENT", language), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(tr("This week", language), color = Color(0xFFD5EEE3), fontSize = 10.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ArrowIcon(up = true, color = Color(0xFFD5EEE3), modifier = Modifier.size(15.dp))
                    Text(tr("STOCK IN", language), color = Color(0xFFD5EEE3), fontSize = 10.sp)
                }
                Text(received.toString(), color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text(tr("units received", language), color = Color(0xFFD5EEE3), fontSize = 10.sp)
            }
            Box(Modifier.width(1.dp).height(68.dp).background(Color(0xFF72A995)))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ArrowIcon(up = false, color = Color(0xFFD5EEE3), modifier = Modifier.size(15.dp))
                    Text(tr("STOCK OUT", language), color = Color(0xFFD5EEE3), fontSize = 10.sp)
                }
                Text(sold.toString(), color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text(tr("units sold", language), color = Color(0xFFD5EEE3), fontSize = 10.sp)
            }
        }
    }
}

private data class BudgetOrderSuggestion(
    val prediction: ProductPrediction,
    val requestedQuantity: Int,
    val fundedQuantity: Int,
    val unitCost: Long
) {
    val requestedCost: Long get() = requestedQuantity.toLong() * unitCost
    val fundedCost: Long get() = fundedQuantity.toLong() * unitCost
}

/** Allocates the available RWF budget to the most urgent recorded stock needs first. */
private fun allocateReplenishmentBudget(
    predictions: List<ProductPrediction>,
    budget: Long
): List<BudgetOrderSuggestion> {
    var remaining = budget.coerceAtLeast(0L)
    return predictions.mapNotNull { prediction ->
        val product = prediction.product
        val needToMinimum = (product.minimum - product.quantity).coerceAtLeast(0)
        val needForForecast = (prediction.forecast7 - product.quantity).coerceAtLeast(0)
        val requested = maxOf(needToMinimum, needForForecast)
        if (requested == 0) return@mapNotNull null
        val unitCost = product.unitCost.coerceAtLeast(0L)
        val funded = when {
            unitCost == 0L -> requested
            else -> minOf(requested.toLong(), remaining / unitCost).toInt()
        }
        if (unitCost > 0L) remaining -= funded.toLong() * unitCost
        BudgetOrderSuggestion(prediction, requested, funded, unitCost)
    }
}

@Composable
private fun DashboardPredictionRecommendations(tx: List<StockTransaction>, products: List<StockProduct>, budget: Long, language: String) {
    val eligible = products.filter { it.active && it.quantity >= 0 && (expiryDays(it.expiry) ?: 999) >= 0 }
    val recommendations = eligible.map { predictProductSales(it, tx) }
        .filter { result ->
            result.product.quantity <= result.product.minimum || result.forecast7 > result.product.quantity
        }
        .sortedWith(compareBy<ProductPrediction> {
            when {
                (expiryDays(it.product.expiry) ?: 999) in 0..7 -> 0
                it.product.quantity <= it.product.minimum -> 1
                it.forecast7 > it.product.quantity -> 2
                else -> 3
            }
        }.thenByDescending { (it.product.minimum - it.product.quantity).coerceAtLeast(0) }
            .thenByDescending { it.forecast7 })
        .take(5)
    val suggestions = allocateReplenishmentBudget(recommendations, budget)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("PREDICTION RECOMMENDATIONS", language), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { }) { Text(tr("Linear regression", language), color = teal, fontSize = 9.sp) }
        }
        if (recommendations.isEmpty()) {
            Text(tr("No urgent prediction-based action. Record daily sales to improve demand estimates.", language), color = muted, fontSize = 10.sp)
        } else suggestions.forEach { suggestion ->
            val result = suggestion.prediction
            val product = result.product
            val days = expiryDays(product.expiry)
            val message = when {
                days != null && days in 0..7 -> "${days} ${tr("days to expiry. Prioritize selling this product before its expiry.", language)}"
                days != null && days in 8..30 -> "${days} ${tr("days to expiry. Monitor sales and avoid over-ordering.", language)}"
                product.quantity <= product.minimum -> tr("Low stock. Review the forecast and reorder if the budget allows.", language)
                result.forecast7 > product.quantity -> tr("Predicted demand is above available stock. Consider replenishing", language) + " ${result.forecast7 - product.quantity} ${displayUnit(product.unit, language)}."
                else -> tr("Current stock appears sufficient for estimated demand.", language)
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (days != null && days <= 7) red else orange).padding(9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(displayProductName(product.name, language) + " · " + tr("7-day demand", language) + ": ${result.forecast7} ${displayUnit(product.unit, language)}", color = ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(message, color = muted, fontSize = 10.sp)
                if (suggestion.requestedQuantity > 0) {
                    Text(
                        tr("Suggested order", language) + ": ${suggestion.requestedQuantity} ${displayUnit(product.unit, language)} · " +
                                "RWF ${money(suggestion.requestedCost)}",
                        color = ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (suggestion.fundedQuantity == suggestion.requestedQuantity)
                            tr("Covered by current budget", language) + " · RWF ${money(suggestion.fundedCost)}"
                        else
                            tr("Within budget", language) + ": ${suggestion.fundedQuantity} / ${suggestion.requestedQuantity} " +
                                    displayUnit(product.unit, language) + " · RWF ${money(suggestion.fundedCost)}",
                        color = if (suggestion.fundedQuantity == suggestion.requestedQuantity) teal else Color(0xFF9B6426),
                        fontSize = 9.sp
                    )
                }
            }
        }
        if (suggestions.isNotEmpty()) {
            val totalRequested = suggestions.sumOf { it.requestedCost }
            val totalFunded = suggestions.sumOf { it.fundedCost }
            Text(
                tr("Purchasing budget", language) + ": RWF ${money(budget)} · " +
                        tr("Prioritized orders", language) + ": RWF ${money(totalFunded)} / ${money(totalRequested)}",
                color = teal, fontSize = 10.sp, fontWeight = FontWeight.Bold
            )
        }
        Text(tr("Open Predictions for the sales chart and full linear regression analysis.", language), color = muted, fontSize = 9.sp)
    }
}

@Composable
private fun InventoryProductsTable(
    products: List<StockProduct>, tx: List<StockTransaction>, language: String,
    onSell: (StockProduct) -> Unit, onRestock: (StockProduct) -> Unit,
    onEdit: (StockProduct) -> Unit, onToggleActive: (StockProduct) -> Unit
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(8.dp)) {
        Text("${products.size} ${tr("products", language)}", color = muted, fontSize = 10.sp, modifier = Modifier.padding(4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Column {
                Row(Modifier.background(pale).padding(vertical = 8.dp)) {
                    TableCell(tr("Product", language), 115.dp, true)
                    TableCell(tr("Quantity", language), 85.dp, true)
                    TableCell(tr("Buying price", language), 95.dp, true)
                    TableCell(tr("Selling price", language), 95.dp, true)
                    TableCell(tr("Expiry", language), 90.dp, true)
                    TableCell(tr("Status", language), 95.dp, true)
                    TableCell(tr("Actions", language), 250.dp, true)
                }
                products.forEach { p ->
                    val days = expiryDays(p.expiry)
                    val status = when { !p.active -> "INACTIVE"; days != null && days < 0 -> "EXPIRED"; p.quantity == 0 -> "STOCKOUT"; p.quantity <= p.minimum -> "LOW STOCK"; else -> "IN STOCK" }
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        TableCell(displayProductName(p.name, language), 115.dp)
                        TableCell("${p.quantity} ${displayUnit(p.unit, language)}", 85.dp)
                        TableCell(money(p.unitCost), 95.dp)
                        TableCell(money(p.sellingPrice), 95.dp)
                        TableCell(p.expiry.ifBlank { "—" }, 90.dp)
                        TableCell(tr(status, language), 95.dp, false, if (status == "IN STOCK") teal else Color(0xFFAC3931))
                        Row(Modifier.width(250.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onEdit(p) }, contentPadding = PaddingValues(horizontal = 3.dp)) { Text(tr("Edit", language), fontSize = 10.sp) }
                            TextButton(onClick = { onSell(p) }, enabled = p.active && p.quantity > 0 && (days == null || days >= 0), contentPadding = PaddingValues(horizontal = 3.dp)) { Text(tr("Sell", language), fontSize = 10.sp) }
                            TextButton(onClick = { if (p.active) onRestock(p) else onToggleActive(p) }, contentPadding = PaddingValues(horizontal = 3.dp)) { Text(if (p.active) "+Stock" else tr("Restore", language), fontSize = 10.sp) }
                            if (p.active) TextButton(onClick = { onToggleActive(p) }, contentPadding = PaddingValues(horizontal = 3.dp)) { Text(tr("Hide", language), fontSize = 10.sp) }
                        }
                    }
                    HorizontalDivider(color = pale)
                }
                if (products.isEmpty()) Text(tr("No products in this view.", language), color = muted, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
            }
        }
    }
}

@Composable
private fun TableCell(value: String, width: androidx.compose.ui.unit.Dp, header: Boolean = false, color: Color = ink) {
    Text(value, modifier = Modifier.width(width).padding(horizontal = 5.dp), color = if (header) muted else color,
        fontSize = if (header) 9.sp else 10.sp, fontWeight = if (header) FontWeight.Bold else FontWeight.Medium, maxLines = 2)
}

@Composable private fun ProductCard(p: StockProduct, language: String, unitsSold: Int, salesRevenue: Long, soldCost: Long,
                                    onSell: () -> Unit, onRestock: () -> Unit, onEdit: () -> Unit, onToggleActive: () -> Unit) {
    val days = expiryDays(p.expiry)
    val isExpired = days != null && days < 0
    val targetStock = maxOf(1, p.minimum * 2)
    val suggestedOrder = maxOf(0, targetStock - p.quantity)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(displayProductName(p.name, language), color = ink, fontWeight = FontWeight.Bold)
                Text(tr("Supplier", language) + ": " + p.supplier.ifBlank { tr("Not set", language) }, color = muted, fontSize = 10.sp)
            }
            Text(tr(if (!p.active) "INACTIVE" else if (isExpired) "EXPIRED · HOLD" else if (p.quantity == 0) "OUT OF STOCK" else if (p.quantity <= p.minimum) "LOW STOCK" else "AVAILABLE", language),
                color = if (!p.active || isExpired || p.quantity == 0) Color(0xFFAC3931) else if (p.quantity <= p.minimum) Color(0xFF9B6426) else teal,
                fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
        Text(tr("Supplier cost", language) + " RWF " + money(p.unitCost) + " / " + displayUnit(p.unit, language) + " · " + tr("Selling price", language) + " RWF " + money(p.sellingPrice) + " / " + displayUnit(p.unit, language), color = ink, fontSize = 11.sp)
        val unitMargin = p.sellingPrice - p.unitCost
        Text(tr("Expected gross margin per unit", language) + ": " + (if (unitMargin < 0) "−" else "+") + "RWF " + money(kotlin.math.abs(unitMargin)),
            color = if (unitMargin < 0) Color(0xFFAC3931) else muted, fontSize = 10.sp)
        Text(tr("On hand", language) + " " + p.quantity + " " + displayUnit(p.unit, language) + " · " + tr("Minimum", language) + " " + p.minimum + " " + displayUnit(p.unit, language), color = muted, fontSize = 11.sp)
        Text(tr("Sold", language) + " " + unitsSold + " " + displayUnit(p.unit, language) + " · " + tr("sales", language) + " RWF " + money(salesRevenue) + " · " + tr("gross profit", language) + " RWF " + money(salesRevenue - soldCost),
            color = if (salesRevenue - soldCost < 0) Color(0xFFAC3931) else teal, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(tr("Remaining stock at cost", language) + ": RWF " + money(p.quantity.toLong() * p.unitCost) + " · " + p.quantity + " " + displayUnit(p.unit, language), color = muted, fontSize = 10.sp)
        if (p.quantity <= p.minimum) Text(tr("Suggested order", language) + ": " + suggestedOrder + " " + displayUnit(p.unit, language) + " to reach " + targetStock + " (2× minimum)",
            color = if (p.quantity == 0) Color(0xFFAC3931) else Color(0xFF9B6426), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        if (p.expiry.isNotBlank()) Text(
            if (isExpired) "EXPIRED on " + p.expiry + " · remove from sale" else "Expiry " + p.expiry +
                    (days?.let { if (it <= 7) " · URGENT: " + it + " days left" else if (it <= 30) " · " + it + " days left" else "" } ?: ""),
            color = if (isExpired) Color(0xFFAC3931) else if (days != null && days <= 7) Color(0xFF9B6426) else muted,
            fontSize = 10.sp, fontWeight = if (isExpired || (days != null && days <= 7)) FontWeight.Bold else FontWeight.Normal)
        if (p.stockedAt > 0) Text(tr("Last stock-in", language) + ": " + SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(p.stockedAt)), color = muted, fontSize = 9.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onEdit) { Text(tr("Edit details", language), color = teal, fontSize = 11.sp) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onToggleActive) { Text(tr(if (p.active) "Deactivate" else "Reactivate", language), color = if (p.active) Color(0xFFAC3931) else teal, fontSize = 11.sp) }
        }
        if (p.active) Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onSell, enabled = p.quantity > 0 && !isExpired) { Text(if (isExpired) tr("Hold expired item", language) else tr("Record sale", language), color = if (isExpired) Color(0xFFAC3931) else ink) }
            Spacer(Modifier.weight(1f))
            Button(onClick = onRestock, colors = ButtonDefaults.buttonColors(containerColor = teal), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                Text(if (p.quantity == 0) "+ " + tr("Restock stockout", language) else "+ " + tr("Stock in", language), fontSize = 11.sp)
            }
        }
        else Text(tr("Archived from active sales; stock history is preserved.", language), color = muted, fontSize = 10.sp)
    }
}
@Composable private fun ActivityRow(item: StockTransaction, language: String) {
    val action = tr(when (item.kind) {
        "sale" -> "SALE"
        "buy" -> "STOCK IN"
        "stockout" -> "STOCKOUT"
        "waste" -> "WRITTEN OFF"
        "adjust" -> "STOCK CORRECTION"
        "edit" -> "PRODUCT UPDATED"
        "deactivate" -> "PRODUCT DEACTIVATED"
        "reactivate" -> "PRODUCT REACTIVATED"
        else -> "EXPENSE"
    }, language)
    val detail = when (item.kind) {
        "sale" -> item.qty.toString() + " " + displayUnit(item.unit, language) + " " + tr("sold", language) + " · " + tr("received", language) + " RWF " + money(item.amount)
        "buy" -> item.qty.toString() + " " + displayUnit(item.unit, language) + " " + tr("received", language) + " · " + tr("cost", language) + " RWF " + money(item.amount)
        "stockout" -> if (item.qty > 0) item.qty.toString() + " " + displayUnit(item.unit, language) + " depleted in the sample scenario; no sale income was entered."
        else tr("Quantity reached zero for", language) + " " + displayUnit(item.unit, language) + ". " + tr("Use Restock stockout to record received stock.", language)
        "waste" -> item.qty.toString() + " " + displayUnit(item.unit, language) + " · " + tr("expired/damaged · loss", language) + " RWF " + money(item.amount)
        "adjust" -> tr("Inventory count corrected by", language) + " " + (if (item.qty > 0) "+" else "") + item.qty + " " + displayUnit(item.unit, language)
        "edit" -> tr("Product details saved; previous unit cost was", language) + " RWF " + money(item.cost)
        "deactivate" -> tr("Hidden from active inventory; record retained", language)
        "reactivate" -> tr("Returned to active inventory", language)
        else -> "Paid RWF " + money(item.amount)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(action + " · " + displayProductName(item.name, language), color = ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(tr(detail, language), color = muted, fontSize = 10.sp)
        }
        Text(SimpleDateFormat("d MMM · HH:mm", Locale.getDefault()).format(Date(item.time)), color = muted, fontSize = 9.sp)
    }
    HorizontalDivider(color = Color(0xFFEAF0ED), thickness = 1.dp)
}
@Composable private fun Watch(title: String, bg: Color, entries: List<String>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        entries.forEach { Text(it, color = muted, fontSize = 11.sp) }
    }
}
@Composable private fun Digits(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.filter(Char::isDigit)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}
@Composable private fun MarketForecast(tx: List<StockTransaction>, products: List<StockProduct>, language: String) {
    val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
    val active = products.filter { it.active }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("CUSTOMER DEMAND & MARKET OUTLOOK", language), color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(tr("A 14-day estimate based on recorded sales over the last 30 days, or the demand you enter for a product. Market prices are entered manually; no live price feed is connected.", language), color = muted, fontSize = 10.sp)
        val rows = active.map { product ->
            val sold30 = tx.filter { it.kind == "sale" && it.time >= cutoff &&
                    (it.productId == product.id || (it.productId.isBlank() && it.name == product.name)) }.sumOf { it.qty }
            val forecast = if (product.demand14 > 0) product.demand14 else (sold30 * 14 + 29) / 30
            Triple(product, forecast, sold30)
        }.sortedByDescending { it.second }.take(6)
        if (rows.isEmpty() || rows.all { it.second == 0 }) {
            Text(tr("Record product sales or enter expected customer demand in product details to create an outlook.", language), color = muted, fontSize = 11.sp)
        }
        rows.filter { it.second > 0 || it.first.marketPrice > 0 }.forEach { (product, forecast, sold30) ->
            val gap = (forecast - product.quantity).coerceAtLeast(0)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pale).padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(displayProductName(product.name, language), color = ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(tr("Estimated demand next 14 days", language) + ": $forecast ${displayUnit(product.unit, language)} · " +
                        tr("available", language) + ": ${product.quantity} · " + tr("suggested restock", language) + ": $gap", color = muted, fontSize = 10.sp)
                Text(tr("Customer signal", language) + ": " + if (product.demand14 > 0)
                    tr("manager-entered expected demand", language) else tr("sales history: ", language) + "$sold30 " + displayUnit(product.unit, language) + " / 30d",
                    color = teal, fontSize = 10.sp)
                when {
                    gap > 0 -> Text(tr("Action: demand may exceed current stock. Check supplier lead time and budget before ordering.", language), color = Color(0xFF9B6426), fontSize = 10.sp)
                    sold30 == 0 && product.demand14 == 0 -> Text(tr("Action: no recent sales were recorded. Ask customers before increasing this order.", language), color = muted, fontSize = 10.sp)
                    else -> Text(tr("Action: stock appears sufficient for this estimate. Review again after recording sales.", language), color = teal, fontSize = 10.sp)
                }
                if (product.sellingPrice < product.unitCost) Text(tr("Warning: selling price is below the recorded unit cost; each sale may lose money.", language), color = Color(0xFFAC3931), fontWeight = FontWeight.Bold, fontSize = 10.sp)
                else Text(tr("Gross margin per unit", language) + ": RWF " + money(product.sellingPrice - product.unitCost), color = muted, fontSize = 10.sp)
                if (product.marketPrice > 0) {
                    val difference = product.sellingPrice - product.marketPrice
                    val comparison = when {
                        difference > 0 -> tr("Your price is above observed market price by", language) + " RWF " + money(difference)
                        difference < 0 -> tr("Your price is below observed market price by", language) + " RWF " + money(-difference)
                        else -> tr("Your price matches the observed market price.", language)
                    }
                    Text(tr("Observed market", language) + ": RWF ${money(product.marketPrice)} · $comparison", color = if (difference > 0) Color(0xFF9B6426) else teal, fontSize = 10.sp)
                } else Text(tr("Add an observed local market price in product details to compare pricing.", language), color = muted, fontSize = 10.sp)
            }
        }
        Text(tr("Planning estimate only. Confirm demand and local prices with customers and suppliers before purchasing.", language), color = muted, fontSize = 9.sp)
    }
}

private data class ProductPrediction(val product: StockProduct, val dailySales: List<Int>, val forecast7: Int, val slope: Double, val intercept: Double, val soldDays: Int)

private fun predictProductSales(product: StockProduct, tx: List<StockTransaction>): ProductPrediction {
    val calendar = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val todayStart = calendar.timeInMillis
    val start = todayStart - 13L * 86400000L
    val daily = (0..13).map { day ->
        val from = start + day * 86400000L
        val to = from + 86400000L
        tx.filter { it.kind == "sale" && it.time >= from && it.time < to &&
                (it.productId == product.id || (it.productId.isBlank() && it.name.equals(product.name, true))) }.sumOf { it.qty }
    }
    val meanX = 6.5
    val meanY = daily.average()
    val denominator = (0..13).sumOf { (it - meanX) * (it - meanX) }
    val slope = if (denominator == 0.0) 0.0 else (0..13).sumOf { i -> (i - meanX) * (daily[i] - meanY) } / denominator
    val intercept = meanY - slope * meanX
    val forecast = (14..20).sumOf { x -> (intercept + slope * x).coerceAtLeast(0.0) }.let { kotlin.math.round(it).toInt() }
    return ProductPrediction(product, daily, forecast, slope, intercept, daily.count { it > 0 })
}

@Composable private fun PredictionPanel(tx: List<StockTransaction>, products: List<StockProduct>, language: String) {
    val search = remember { mutableStateOf("") }
    val active = products.filter { it.active }
    val predictions = active.map { predictProductSales(it, tx) }.sortedByDescending { it.forecast7 }
    val visiblePredictions = predictions.filter { result ->
        search.value.isBlank() || result.product.name.contains(search.value.trim(), ignoreCase = true) ||
                displayProductName(result.product.name, language).contains(search.value.trim(), ignoreCase = true)
    }
    val lowStock = active.filter { it.quantity <= it.minimum && (expiryDays(it.expiry) ?: 999) >= 0 }
    val expiringSoon = active.filter { (expiryDays(it.expiry) ?: 999) in 0..30 && it.quantity > 0 }
    val weeklyDailyForecast = (14..20).map { day ->
        predictions.sumOf { result -> (result.intercept + result.slope * day).coerceAtLeast(0.0) }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("DEMAND FORECAST", language), color = ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(tr("Expected demand · next 7 days", language), color = muted, fontSize = 10.sp)
                }
                Text("+ " + weeklyDailyForecast.sum().toInt(), color = teal, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Canvas(Modifier.fillMaxWidth().height(155.dp)) {
                val maxValue = (weeklyDailyForecast.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
                val gap = size.width * 0.025f
                val barWidth = (size.width - gap * 8) / 7f
                val chartTop = 8f
                val chartBottom = size.height - 24f
                weeklyDailyForecast.forEachIndexed { index, value ->
                    val height = ((value / maxValue).toFloat() * (chartBottom - chartTop) * 0.88f).coerceAtLeast(3f)
                    val left = gap + index * (barWidth + gap)
                    drawRoundRect(
                        color = if (index == 5) Color(0xFF176B4D) else Color(0xFFD6E9DE),
                        topLeft = Offset(left, chartBottom - height),
                        size = androidx.compose.ui.geometry.Size(barWidth, height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f, 12f)
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("Tue", "Wed", "Thu", "Fri", "Sat", "Sun", "Mon").map { tr(it, language) }.forEach {
                    Text(it, color = muted, fontSize = 9.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            Text(tr("Forecast is calculated from recorded daily sales using linear regression. It is an estimate, not a guaranteed order quantity.", language), color = muted, fontSize = 9.sp)
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(tr("STOCK PREDICTIONS", language), color = ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(tr("Linear regression estimates demand for the next 7 days using each product's daily sales over the last 14 days. Record sales regularly to improve the estimate.", language), color = muted, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Tile(tr("PRODUCTS ANALYSED", language), active.size.toString(), mint, Modifier.weight(1f))
                Tile(tr("LOW STOCK", language), lowStock.size.toString(), orange, Modifier.weight(1f))
                Tile(tr("EXPIRING ≤ 30 DAYS", language), expiringSoon.size.toString(), red, Modifier.weight(1f))
            }
        }
        OutlinedTextField(
            value = search.value,
            onValueChange = { search.value = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Text("⌕", color = teal, fontSize = 24.sp) },
            placeholder = { Text(tr("Search products", language)) },
            shape = RoundedCornerShape(14.dp)
        )
        if (predictions.isEmpty()) {
            Watch(tr("No prediction data", language), pale, listOf(tr("Add active products and record sales to generate demand predictions.", language)))
        } else if (visiblePredictions.isEmpty()) {
            Watch(tr("No matching products", language), pale, listOf(tr("Try another product name.", language)))
        }
        visiblePredictions.take(8).forEach { result ->
            val product = result.product
            val daysLeft = expiryDays(product.expiry)
            val restockQty = (result.forecast7 - product.quantity).coerceAtLeast(0)
            val maxDaily = (result.dailySales.maxOrNull() ?: 0).coerceAtLeast(1).toDouble()
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(displayProductName(product.name, language), color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text("${result.forecast7} ${displayUnit(product.unit, language)} / 7d", color = teal, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
                Text(tr("14-day sales history and 7-day linear regression forecast", language), color = muted, fontSize = 9.sp)
                Canvas(Modifier.fillMaxWidth().height(125.dp)) {
                    val left = 8f; val right = size.width - 8f; val top = 8f; val bottom = size.height - 10f
                    val scale = (maxDaily * 1.3).coerceAtLeast(result.forecast7 / 7.0 * 1.3).coerceAtLeast(1.0)
                    fun point(x: Int, y: Double): Offset = Offset(left + (right-left) * x / 20f, bottom - ((y.coerceAtLeast(0.0) / scale).toFloat() * (bottom-top)))
                    drawLine(Color(0xFFE1E8EF), Offset(left, bottom), Offset(right, bottom), strokeWidth = 1f)
                    for (i in 0 until 13) drawLine(Color(0xFF168B83), point(i, result.dailySales[i].toDouble()), point(i+1, result.dailySales[i+1].toDouble()), strokeWidth = 3f)
                    for (i in 0..13) drawCircle(Color(0xFF168B83), 3.5f, point(i, result.dailySales[i].toDouble()))
                    drawLine(Color(0xFFE09A32), point(13, result.dailySales[13].toDouble()), point(14, (result.intercept + result.slope*14).coerceAtLeast(0.0)), strokeWidth = 3f)
                    for (i in 14 until 20) drawLine(Color(0xFFE09A32), point(i, (result.intercept + result.slope*i).coerceAtLeast(0.0)), point(i+1, (result.intercept + result.slope*(i+1)).coerceAtLeast(0.0)), strokeWidth = 3f)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("● " + tr("Recorded sales", language), color = Color(0xFF168B83), fontSize = 9.sp)
                    Text("● " + tr("Predicted demand", language), color = Color(0xFFE09A32), fontSize = 9.sp)
                }
                Text(tr("Current quantity", language) + ": ${product.quantity} ${displayUnit(product.unit, language)} · " + tr("estimated 7-day demand", language) + ": ${result.forecast7}", color = ink, fontSize = 10.sp)
                when {
                    daysLeft != null && daysLeft < 0 -> Text(tr("URGENT: expired stock. Do not sell; remove it from sale and record a write-off.", language), color = Color(0xFFAC3931), fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    daysLeft != null && daysLeft <= 30 && product.quantity > 0 -> Text(tr("EXPIRY ADVICE: ", language) + "${daysLeft} " + tr("days remaining. Prioritize this batch for sale before its expiry; do not sell after the expiry date.", language), color = Color(0xFF9B6426), fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    product.quantity == 0 -> Text(tr("STOCKOUT ADVICE: check customer demand and supplier lead time before restocking.", language), color = Color(0xFFAC3931), fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    product.quantity <= product.minimum -> Text(tr("LOW-STOCK ADVICE: reorder soon if demand is continuing. Check the purchasing budget and supplier lead time.", language), color = Color(0xFF9B6426), fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    restockQty > 0 -> Text(tr("DEMAND ADVICE: predicted demand is higher than current stock. Consider ordering about", language) + " $restockQty " + displayUnit(product.unit, language) + ".", color = Color(0xFF9B6426), fontSize = 10.sp)
                    else -> Text(tr("STOCK ADVICE: current quantity appears sufficient for the estimated demand. Review after new sales.", language), color = teal, fontSize = 10.sp)
                }
                if (result.soldDays < 3) Text(tr("Limited sales history: this estimate is preliminary. Record more sales for a more useful trend.", language), color = muted, fontSize = 9.sp)
            }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("PRIORITY ACTIONS", language), color = ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (lowStock.isEmpty() && expiringSoon.isEmpty()) Text(tr("No low-stock or near-expiry products need attention right now.", language), color = teal, fontSize = 10.sp)
            lowStock.forEach { Text("• ${displayProductName(it.name, language)}: " + tr("low stock", language) + " (${it.quantity} / min ${it.minimum}). " + tr("Review demand and reorder if needed.", language), color = Color(0xFF9B6426), fontSize = 10.sp) }
            expiringSoon.forEach { item -> Text("• ${displayProductName(item.name, language)}: " + (expiryDays(item.expiry) ?: 0) + " " + tr("days to expiry. Use FIFO and do not sell after expiry.", language), color = if ((expiryDays(item.expiry) ?: 0) <= 7) Color(0xFFAC3931) else Color(0xFF9B6426), fontSize = 10.sp) }
        }
        Text(tr("Planning support only: linear regression uses recorded sales, not external market data. Confirm orders with customers, suppliers and your budget.", language), color = muted, fontSize = 9.sp)
    }
}

@Composable private fun StockoutLedger(products: List<StockProduct>, tx: List<StockTransaction>, language: String) {
    val depleted = products.filter { it.active && it.quantity == 0 }
    val events = tx.filter { it.kind == "stockout" }.sortedByDescending { it.time }.distinctBy { it.productId.ifBlank { it.name } }.take(8)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFFFFF2F0)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(tr("CURRENT STOCKOUT", language) + " · " + depleted.size, color = Color(0xFF9E3D39), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        if (depleted.isEmpty()) Text(tr("No active products are currently at zero. Previous stockout events remain in the activity record below.", language), color = muted, fontSize = 10.sp)
        depleted.forEach { product ->
            Text("• ${displayProductName(product.name, language)} · ${tr("Suggested order", language)}: ${maxOf(1, product.minimum * 2)} ${displayUnit(product.unit, language)} · ${product.supplier.ifBlank { tr("Not set", language) }}",
                color = ink, fontSize = 11.sp)
        }
        HorizontalDivider(color = Color(0xFFF0DAD7))
        Text(tr("RECENT STOCKOUT EVENTS", language), color = muted, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        if (events.isEmpty()) Text(tr("No stockout events are recorded yet. Record a sale that reaches zero to create one.", language), color = muted, fontSize = 10.sp)
        events.forEach { event ->
            val current = products.firstOrNull { it.id == event.productId || (event.productId.isBlank() && it.name == event.name) }
            Text("• ${displayProductName(event.name, language)} · ${SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(event.time))}" +
                    if (current?.quantity == 0) " · " + tr("still at zero", language) else " · " + tr("restocked since", language),
                color = muted, fontSize = 10.sp)
        }
    }
}

@Composable private fun ProductDialog(initial: StockProduct?, allProducts: List<StockProduct>, language: String, defaultMinimum: Int, close: () -> Unit, saveProduct: (StockProduct) -> Unit) {
    val name = remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    val supplier = remember(initial?.id) { mutableStateOf(initial?.supplier ?: "") }
    val qty = remember(initial?.id) { mutableStateOf(initial?.quantity?.toString() ?: "0") }
    val min = remember(initial?.id) { mutableStateOf(initial?.minimum?.toString() ?: defaultMinimum.toString()) }
    val cost = remember(initial?.id) { mutableStateOf(initial?.unitCost?.toString() ?: "") }
    val price = remember(initial?.id) { mutableStateOf(initial?.sellingPrice?.toString() ?: "") }
    val marketPrice = remember(initial?.id) { mutableStateOf(initial?.marketPrice?.takeIf { it > 0 }?.toString() ?: "") }
    val demand14 = remember(initial?.id) { mutableStateOf(initial?.demand14?.takeIf { it > 0 }?.toString() ?: "") }
    val expiry = remember(initial?.id) { mutableStateOf(initial?.expiry ?: "") }
    val unit = remember(initial?.id) { mutableStateOf(initial?.unit ?: "pieces") }
    val unitMenu = remember(initial?.id) { mutableStateOf(false) }
    val error = remember(initial?.id) { mutableStateOf("") }
    val duplicate = name.value.isNotBlank() && allProducts.any {
        it.name.equals(name.value.trim(), ignoreCase = true) && it.id != initial?.id
    }
    val expiryDate = parseDate(expiry.value)
    val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("Africa/Kigali")
    }.format(Date())
    val expiryOkay = expiryDate != null && expiry.value.trim().matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && expiry.value.trim() > todayIso
    val valid = name.value.isNotBlank() && !duplicate && (qty.value.toIntOrNull() ?: -1) >= 0 &&
            (min.value.toIntOrNull() ?: -1) >= 0 && (cost.value.toLongOrNull() ?: -1L) >= 0 &&
            (price.value.toLongOrNull() ?: -1L) >= 0 && expiryOkay &&
            (marketPrice.value.isBlank() || (marketPrice.value.toLongOrNull() ?: -1L) >= 0) &&
            (demand14.value.isBlank() || (demand14.value.toIntOrNull() ?: -1) >= 0)
    AlertDialog(onDismissRequest = close, title = { Text(tr(if (initial == null) "Add product" else "Edit product", language)) }, text = {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(tr("All products require an expiry date in YYYY-MM-DD format.", language), color = muted, fontSize = 10.sp)
            OutlinedTextField(name.value, { name.value = it; error.value = "" }, label = { Text(tr("Product name", language)) }, singleLine = true)
            OutlinedTextField(supplier.value, { supplier.value = it }, label = { Text(tr("Supplier / seller", language)) }, singleLine = true)
            Box {
                OutlinedButton(onClick = { unitMenu.value = true }) { Text(tr("Stock unit", language) + ": " + displayUnit(unit.value, language)) }
                DropdownMenu(expanded = unitMenu.value, onDismissRequest = { unitMenu.value = false }) {
                    listOf("pieces", "boxes", "bottles", "packs", "bags", "cans", "jars", "kg", "litres").forEach { option ->
                        DropdownMenuItem(text = { Text(displayUnit(option, language)) }, onClick = { unit.value = option; unitMenu.value = false })
                    }
                }
            }
            Digits(tr("Quantity on hand", language) + " (" + displayUnit(unit.value, language) + ")", qty.value) { qty.value = it; error.value = "" }
            Digits(tr("Minimum stock", language) + " (" + displayUnit(unit.value, language) + ")", min.value) { min.value = it; error.value = "" }
            Digits(tr("Supplier unit cost (RWF)", language), cost.value) { cost.value = it; error.value = "" }
            Digits(tr("Selling price (RWF)", language), price.value) { price.value = it; error.value = "" }
            Digits(tr("Observed local market price / unit (RWF, optional)", language), marketPrice.value) { marketPrice.value = it; error.value = "" }
            Digits(tr("Expected customer demand / next 14 days (optional)", language), demand14.value) { demand14.value = it; error.value = "" }
            OutlinedTextField(expiry.value, { expiry.value = it; error.value = "" }, label = { Text(tr("Expiry date YYYY-MM-DD", language)) }, singleLine = true)
            if (duplicate) Text(tr("A product with this name already exists. Edit that product instead.", language), color = Color(0xFFAC3931), fontSize = 10.sp)
            if (!expiryOkay) Text(tr(if (expiryDate == null) "Enter a valid expiry date as YYYY-MM-DD." else "Expiry date must be in the future (after today).", language), color = Color(0xFFAC3931), fontSize = 10.sp)
            if (error.value.isNotBlank()) Text(tr(error.value, language), color = Color(0xFFAC3931), fontWeight = FontWeight.Bold, fontSize = 11.sp)
            if (initial != null) Text(tr("Changing quantity records a stock-count correction in the activity book.", language), color = muted, fontSize = 10.sp)
        }
    }, confirmButton = { TextButton(onClick = {
        val currentToday = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("Africa/Kigali")
        }.format(Date())
        val currentExpiryValid = parseDate(expiry.value) != null &&
                expiry.value.trim().matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && expiry.value.trim() > currentToday
        if (!valid || !currentExpiryValid) {
            error.value = if (!currentExpiryValid) tr("Expiry date must be a valid future date (after today).", language)
            else tr("Please complete the required fields and use a unique product name.", language)
        } else {
            saveProduct(StockProduct(name.value.trim(), qty.value.toInt(), min.value.toInt(), cost.value.toLong(),
                price.value.toLong(), supplier.value.trim(), expiry.value.trim(), initial?.stockedAt ?: 0L,
                initial?.id ?: UUID.randomUUID().toString(), initial?.active ?: true, unit.value,
                marketPrice.value.toLongOrNull() ?: 0L, demand14.value.toIntOrNull() ?: 0))
        }
    }) { Text(tr(if (initial == null) "Save product" else "Save changes", language), color = teal, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", language)) } })
}
@Composable private fun RestockDialog(p: StockProduct, language: String, close: () -> Unit, receive: (Int, Long) -> Unit) {
    val qty = remember { mutableStateOf("") }; val cost = remember { mutableStateOf(p.unitCost.toString()) }
    val count = qty.value.toIntOrNull() ?: 0; val each = cost.value.toLongOrNull() ?: 0
    AlertDialog(onDismissRequest = close, title = { Text(tr("Stock in", language) + " " + displayProductName(p.name, language)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Supplier", language) + ": " + p.supplier.ifBlank { tr("Not set", language) }, color = muted)
            Digits(tr("Quantity received", language) + " (" + displayUnit(p.unit, language) + ")", qty.value) { qty.value = it }; Digits(tr("Actual unit cost (RWF)", language), cost.value) { cost.value = it }
            Text(tr("Total purchase", language) + ": RWF " + money(count.toLong() * each), color = teal)
        }
    }, confirmButton = { TextButton(enabled = count > 0, onClick = { receive(count, each) }) { Text(tr("Record stock-in", language), color = teal) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", language)) } })
}
@Composable private fun SaleDialog(p: StockProduct, language: String, close: () -> Unit, record: (Int, Long) -> Unit) {
    val quantity = remember(p.id) { mutableStateOf("1") }
    val price = remember(p.id) { mutableStateOf(p.sellingPrice.toString()) }
    val count = quantity.value.toIntOrNull() ?: 0
    val unitPrice = price.value.toLongOrNull() ?: -1L
    val valid = count in 1..p.quantity && unitPrice >= 0
    AlertDialog(onDismissRequest = close, title = { Text(tr("Record sale", language) + " · " + displayProductName(p.name, language)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(tr("Available", language) + ": " + p.quantity + " " + displayUnit(p.unit, language) + " · cost RWF " + money(p.unitCost) + " each", color = muted, fontSize = 11.sp)
            Digits(tr("Quantity sold", language) + " (max " + p.quantity + " " + displayUnit(p.unit, language) + ")", quantity.value) { quantity.value = it }
            Digits(tr("Actual selling price per unit (RWF)", language), price.value) { price.value = it }
            Text(tr("Sale total", language) + " RWF " + money(if (unitPrice >= 0) count.toLong() * unitPrice else 0) +
                    " · " + tr("estimated gross profit", language) + " RWF " + money(if (unitPrice >= 0) count.toLong() * (unitPrice - p.unitCost) else 0),
                color = if (unitPrice >= 0 && unitPrice < p.unitCost) Color(0xFFAC3931) else teal, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(tr("Recording the full available quantity will show this item as STOCKOUT.", language), color = muted, fontSize = 10.sp)
        }
    }, confirmButton = { TextButton(enabled = valid, onClick = { record(count, unitPrice) }) { Text(tr("Save sale", language), color = teal) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", language)) } })
}
@Composable private fun WriteOffDialog(p: StockProduct, language: String, close: () -> Unit, confirm: (Int) -> Unit) {
    val quantity = remember { mutableStateOf(p.quantity.toString()) }
    val count = (quantity.value.toIntOrNull() ?: 0).coerceAtMost(p.quantity)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Write off expired stock", language)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(displayProductName(p.name, language) + " · " + tr("expired date", language) + ": " + p.expiry, color = muted)
                Digits(tr("Units to remove", language) + " (max " + p.quantity + ")", quantity.value) { quantity.value = it }
                Text(tr("Recorded inventory loss", language) + ": RWF " + money(count.toLong() * p.unitCost), color = Color(0xFFAC3931), fontWeight = FontWeight.Bold)
                Text(tr("This lowers stock and profit. It does not reduce cash again because the purchase was already paid.", language), color = muted, fontSize = 10.sp)
            }
        },
        confirmButton = { TextButton(enabled = count > 0, onClick = { confirm(count) }) { Text(tr("Confirm write-off", language), color = Color(0xFFAC3931)) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", language)) } }
    )
}
@Composable private fun ProductStatusDialog(p: StockProduct, language: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr(if (p.active) "Deactivate product?" else "Reactivate product?", language)) },
        text = { Text(if (p.active)
            tr("This hides", language) + " " + displayProductName(p.name, language) + " " + tr("from active inventory and prevents quick sales. Its product data, quantity, and history stay saved. Find it under", language) +
                    " " + tr("Inventory", language) + " → " + tr("Inactive", language) + " " + tr("to reactivate it.", language)
        else tr("This returns", language) + " " + displayProductName(p.name, language) + " " + tr("to active inventory. Its saved quantity and history will be kept.", language), color = muted) },
        confirmButton = { TextButton(onClick = confirm) { Text(tr(if (p.active) "Deactivate" else "Reactivate", language), color = if (p.active) Color(0xFFAC3931) else teal) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", language)) } }
    )
}
@Composable private fun NumberDialog(title: String, language: String, initial: Long, close: () -> Unit, saveAmount: (Long) -> Unit) {
    val value = remember { mutableStateOf(if (initial == 0L) "" else initial.toString()) }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Digits(tr("Amount (RWF)", language), value.value) { value.value = it } },
        confirmButton = { TextButton(enabled = (value.value.toLongOrNull() ?: -1) >= 0, onClick = { saveAmount(value.value.toLong()) }) { Text(tr("Save", language), color = teal) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", language)) } })
}
@Composable private fun ExpenseDialog(language: String, close: () -> Unit, saveExpense: (String, Long) -> Unit) {
    val categories = listOf("Manpower", "Electricity", "Security", "Rent", "Transport", "Maintenance", "Communication", "Other")
    val category = remember { mutableStateOf(categories.first()) }
    val details = remember { mutableStateOf("") }; val amount = remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text(tr("Operating expense", language)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(tr("Choose a business cost", language), color = muted, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                categories.forEach { item ->
                    FilterChip(selected = category.value == item, onClick = { category.value = item }, label = { Text(tr(item, language), fontSize = 10.sp) })
                }
            }
            OutlinedTextField(details.value, { details.value = it }, label = { Text(tr(if (category.value == "Other") "Describe expense" else "Details (optional)", language)) }, singleLine = true)
            Digits(tr("Amount paid (RWF)", language), amount.value) { amount.value = it }
        }
    }, confirmButton = { TextButton(enabled = (amount.value.toLongOrNull() ?: 0) > 0 && (category.value != "Other" || details.value.isNotBlank()),
        onClick = { saveExpense(category.value + if (details.value.isNotBlank()) " · " + details.value.trim() else "", amount.value.toLong()) }) { Text(tr("Save expense", language), color = teal) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", language)) } })
}
private fun money(n: Long) = NumberFormat.getIntegerInstance(Locale.US).format(n)
private val translationMaps = mutableMapOf<String, Map<String, String>>()
private fun displayProductName(name: String, language: String): String {
    val key = name.trim().lowercase(Locale.ROOT)
    return when (language) {
        "Kinyarwanda" -> when (key) {
            "rice" -> "Umuceri"
            "sugar" -> "Isukari"
            "beans" -> "Ibishyimbo"
            "cooking oil" -> "Amavuta yo guteka"
            "soap" -> "Isabune"
            else -> name
        }
        "French" -> when (key) {
            "rice" -> "Riz"
            "sugar" -> "Sucre"
            "beans" -> "Haricots"
            "cooking oil" -> "Huile de cuisson"
            "soap" -> "Savon"
            else -> name
        }
        else -> name
    }
}

private fun tr(text: String, language: String): String {
    if (language == "English") return text
    val dictionary = synchronized(translationMaps) {
        translationMaps.getOrPut(language) {
            when (language) {
                "KinyarwandaOld" -> mapOf(
                    "Tue" to "Ku wa Kabiri",
                    "Wed" to "Ku wa Gatatu",
                    "Thu" to "Ku wa Kane",
                    "Fri" to "Ku wa Gatanu",
                    "Sat" to "Ku wa Gatandatu",
                    "Sun" to "Ku Cyumweru",
                    "Mon" to "Ku wa Mbere",

                    "Home" to "Ahabanza", "Inventory" to "Ububiko", "Reports" to "Raporo", "More" to "Ibindi",
                    "Go to top" to "Jya hejuru", "Go to bottom" to "Jya hasi",
                    "EXPIRING WITHIN 7 DAYS" to "BIZARANGIRA MU MINSI 7",
                    "STOCK PREDICTIONS" to "IBITEGANYIJWE KU BUBIKO",
                    "DEMAND FORECAST" to "ITEGANYAGIHE RY'IBIKENEWE",
                    "Expected demand · next 7 days" to "Ibiteganyijwe mu minsi 7 iri imbere",
                    "Forecast is calculated from recorded daily sales using linear regression. It is an estimate, not a guaranteed order quantity." to "Iteganyagihe rishingiye ku byagurishijwe buri munsi hakoreshejwe linear regression. Ni igereranya, si umubare w'ibicuruzwa ugomba kugurwa byanze bikunze.",
                    "PRODUCTS ANALYSED" to "IBICURUZWA BYASUZUMWE",
                    "EXPIRING ≤ 30 DAYS" to "BIZARANGIRA MU MINSI 30",
                    "Linear regression estimates demand for the next 7 days using each product's daily sales over the last 14 days. Record sales regularly to improve the estimate." to "Linear regression igereranya ibikenewe mu minsi 7 hashingiwe ku byagurishijwe buri munsi mu minsi 14 ishize. Komeza kwandika ibyagurishijwe kugira ngo igereranya rirusheho kuba ryiza.",
                    "No prediction data" to "Nta makuru ahagije yo guteganya",
                    "Add active products and record sales to generate demand predictions." to "Ongeramo ibicuruzwa bikora kandi wandike ibyagurishijwe kugira ngo ubone ibiteganyijwe.",
                    "14-day sales history and 7-day linear regression forecast" to "Amateka y'ibyagurishijwe mu minsi 14 n'iteganyagihe ry'iminsi 7 rya linear regression",
                    "Recorded sales" to "Ibyagurishijwe byanditswe", "Predicted demand" to "Ibikenewe biteganyijwe",
                    "Current quantity" to "Umubare uhari", "estimated 7-day demand" to "ibikenewe biteganyijwe mu minsi 7",
                    "URGENT: expired stock. Do not sell; remove it from sale and record a write-off." to "IHUTIRWA: ibicuruzwa byarengeje igihe. Ntubigure; bikure mu bicuruzwa bigurishwa kandi wandike igihombo.",
                    "EXPIRY ADVICE: " to "INAMA KU ITARIKI YO KURANGIRA: ",
                    "days remaining. Prioritize this batch for sale before its expiry; do not sell after the expiry date." to "iminsi isigaye. Banza kugurisha ibi bicuruzwa mbere y'uko birangira; ntubigure igihe byarengeje.",
                    "STOCKOUT ADVICE: check customer demand and supplier lead time before restocking." to "INAMA: ububiko bwashize. Banza urebe ibyo abakiriya bakeneye n'igihe utanga ibicuruzwa azamara.",
                    "LOW-STOCK ADVICE: reorder soon if demand is continuing. Check the purchasing budget and supplier lead time." to "INAMA: ububiko buri hasi. Ongera utegeke niba bikomeje gukenerwa; banza urebe ingengo y'imari n'igihe utanga ibicuruzwa azamara.",
                    "DEMAND ADVICE: predicted demand is higher than current stock. Consider ordering about" to "INAMA: ibikenewe biteganyijwe biruta ububiko buhari. Tekereza gutumiza hafi ya",
                    "STOCK ADVICE: current quantity appears sufficient for the estimated demand. Review after new sales." to "INAMA: ububiko buhari bushobora guhaza ibikenewe biteganyijwe. Ongera ubisuzume nyuma yo kwandika ibindi byagurishijwe.",
                    "Limited sales history: this estimate is preliminary. Record more sales for a more useful trend." to "Amateka y'ibyagurishijwe ni make: iri gereranya riracyari irya mbere. Andika ibindi byagurishijwe kugira ngo ubone ibisubizo byizewe kurushaho.",
                    "PRIORITY ACTIONS" to "IBIKORWA BYIHUTIRWA",
                    "No low-stock or near-expiry products need attention right now." to "Nta bicuruzwa biri hasi mu bubiko cyangwa bigiye kurangira bisaba kwitabwaho ubu.",
                    "low stock" to "ububiko buri hasi", "Review demand and reorder if needed." to "Suzuma ibikenewe wongere utegeke niba bikenewe.",
                    "days to expiry. Use FIFO and do not sell after expiry." to "iminsi isigaye ngo birangire. Banza ugurishe ibyinjiye mbere kandi ntugurishe ibyarangiye.",
                    "Planning support only: linear regression uses recorded sales, not external market data. Confirm orders with customers, suppliers and your budget." to "Ni ubufasha mu igenamigambi gusa: linear regression ikoresha ibyagurishijwe byanditswe, si amakuru yo ku isoko. Emeza ibyo utegeka ubaze abakiriya, abatanga ibicuruzwa kandi urebe ingengo y'imari.",

                    "Shop overview" to "Incamake y'ubucuruzi", "Products and stock" to "Ibicuruzwa n'ububiko",
                    "Business reports" to "Raporo z'ubucuruzi", "Business tools" to "Ibikoresho by'ubucuruzi",
                    "PRODUCTS" to "IBICURUZWA", "IN STOCK" to "BIHARI", "STOCKOUT" to "BYASHIZE", "RESTOCK" to "KONGERA",
                    "Products" to "Ibicuruzwa", "Add product" to "Ongeraho igicuruzwa", "All" to "Byose", "Available" to "Bihari",
                    "Stockout" to "Byashize", "Restock" to "Kongera ububiko", "New stock" to "Ibishya", "Expiring" to "Bigiye kurangira", "Inactive" to "Bidakora",
                    "PROFIT & LOSS · TODAY" to "INYUNGU N'IGIHOMBO · UYU MUNSI", "BUSINESS SETTINGS" to "IBYO GUHINDURA MU BUCURUZI",
                    "APP LANGUAGE" to "URURIMI RW'APP", "SAMPLE INVENTORY" to "IBICURUZWA BY'URUGERO",
                    "Add sample products" to "Ongeraho ibicuruzwa by'urugero", "Save this report as CSV" to "Bika iyi raporo muri CSV",
                    "CURRENT BUSINESS VALUE" to "AGACIRO K'UBUCURUZI", "URGENT SHOP ALERTS" to "IBIBAZO BYIHUTIRWA",
                    "TODAY'S SALES & CLOSING STOCK" to "IBYAGURISHIJWE N'UBUBIKO BUSIGAYE UYU MUNSI", "Record sale" to "Andika igicuruzwa cyagurishijwe",
                    "Edit details" to "Hindura amakuru", "Reactivate" to "Ongera ukore", "Deactivate" to "Hagarika",
                    "Starting capital" to "Igishoro", "Update starting capital" to "Hindura igishoro", "Purchasing budget" to "Ingengo yo kugura",
                    "Update purchasing budget" to "Hindura ingengo yo kugura", "ACTIVITY BOOK" to "IGITABO CY'IBIKORWA", "records" to "ibyanditswe",
                    "Save product" to "Bika igicuruzwa", "Save changes" to "Bika impinduka", "Cancel" to "Hagarika",
                    "Product name" to "Izina ry'igicuruzwa", "Supplier / seller" to "Utanga ibicuruzwa / umucuruzi",
                    "Quantity on hand" to "Umubare uhari", "Minimum stock" to "Umubare ntarengwa w'ububiko",
                    "Supplier unit cost (RWF)" to "Igiciro cyo kugura kimwe (RWF)", "Selling price (RWF)" to "Igiciro cyo kugurisha (RWF)",
                    "Observed local market price / unit (RWF, optional)" to "Igiciro kigaragara ku isoko hafi / kimwe (RWF, si ngombwa)",
                    "Expected customer demand / next 14 days (optional)" to "Ibiteganyijwe kugurwa mu minsi 14 iri imbere (si ngombwa)",
                    "Expiry date YYYY-MM-DD" to "Itariki yo kurangira YYYY-MM-DD", "Stock unit" to "Igipimo cy'ububiko",
                    "Save sale" to "Bika igurisha", "Record stock-in" to "Bika ibyinjiye mu bubiko",
                    "Stock in" to "Kwinjiza mu bubiko", "Quantity received" to "Umubare wakiriwe", "Quantity sold" to "Umubare wagurishijwe",
                    "Actual unit cost (RWF)" to "Igiciro nyacyo cyo kugura kimwe (RWF)", "Actual selling price per unit (RWF)" to "Igiciro nyacyo cyo kugurisha kimwe (RWF)",
                    "Cash" to "Amafaranga", "Inventory at cost" to "Agaciro k'ibicuruzwa ku giciro cyo kubigura", "Edit" to "Hindura",
                    "Sales today" to "Ibyagurishijwe uyu munsi", "Expired stock written off" to "Ibicuruzwa byarengeje igihe byakuwe mu bubiko",
                    "Profit / loss today" to "Inyungu / igihombo uyu munsi", "All-time profit / loss" to "Inyungu / igihombo kugeza ubu",
                    "Stock purchases today (cash flow)" to "Ibyaguzwe uyu munsi (amafaranga yasohotse)",
                    "Profit = sales − cost of sold goods − entered expenses." to "Inyungu = ibyagurishijwe − ikiguzi cyo kubigura − ibindi byishyuwe.",
                    "Check these items before selling or placing a new order." to "Banza ugenzure ibi bicuruzwa mbere yo kubigurisha cyangwa kongera kubitumiza.",
                    "REMOVE EXPIRED STOCK" to "KURAMO IBYARENGEJE IGIHE", "EXPIRING WITHIN 7 DAYS" to "BIZARANGIRA MU MINSI 7",
                    "RESTOCK WATCH" to "KURIKIRANA UBUBIKO BUKENEYE KONGERWA", "EXPIRY WATCH" to "KURIKIRANA IGIHE CYO KURANGIRA",
                    "All products are above minimum stock." to "Ibicuruzwa byose birenze umubare muto wagenwe.", "Nothing expires within 30 days." to "Nta gicuruzwa kizashira mu minsi 30.",
                    "EXPIRED STOCK · write off to remove from inventory" to "IBYARENGEJE IGIHE · andika igihombo ubikure mu bubiko", "Write off" to "Andika igihombo",
                    "Supplier" to "Utanga ibicuruzwa", "low" to "bike", "loss" to "igihombo",
                    "Sales, stock received and business expenses, newest first" to "Ibyagurishijwe, ibyinjiye mu bubiko n'ibindi byishyuwe, bishya mbere",
                    "No activity yet. Use Record sale, Stock in, or Record operating expense to start the book." to "Nta gikorwa kirandikwa. Koresha Andika igurisha, Kwinjiza mu bubiko cyangwa Andika ikiguzi cy'ubucuruzi.",
                    "Closing stock now" to "Ububiko busigaye ubu", "at cost" to "ku giciro cyo kugura",
                    "Add products to see the closing stock list." to "Ongeraho ibicuruzwa kugira ngo ubone urutonde rw'ibisigaye.",
                    "Operating expense" to "Ikiguzi cy'ubucuruzi", "Amount paid (RWF)" to "Amafaranga yishyuwe (RWF)",
                    "Choose a business cost" to "Hitamo ubwoko bw'ikiguzi",
                    "English" to "Icyongereza", "Kinyarwanda" to "Ikinyarwanda", "French" to "Igifaransa",
                    "Manpower" to "Abakozi", "Electricity" to "Amashanyarazi", "Security" to "Umutekano", "Rent" to "Ubukode",
                    "Transport" to "Ubwikorezi", "Maintenance" to "Gusana", "Communication" to "Itumanaho", "Other" to "Ikindi",
                    "Details (optional)" to "Ibisobanuro (si ngombwa)", "Describe expense" to "Sobanura ikiguzi", "Save expense" to "Bika ikiguzi",
                    "Edit product" to "Hindura igicuruzwa", "INACTIVE" to "NTIGIKORA", "EXPIRED · HOLD" to "CYARARENGEJE · NTUGURISHE",
                    "BUSINESS REPORTS" to "RAPORO Z'UBUCURUZI",
                    "OUT OF STOCK" to "CYASHIZE", "LOW STOCK" to "KIRI KUJYA MURI NKEYA", "AVAILABLE" to "KIRAHARI",
                    "Low stock" to "Ububiko buke", "Out of stock" to "Byashize", "Expired" to "Byarengeje igihe",
                    "LIVE PRODUCT MIX" to "IMITERERE Y'IBICURUZWA", "Share of active product types by stock status" to "Ijanisha ry'ibicuruzwa bikora ukurikije uko ububiko buhagaze",
                    "Add active products to see this chart." to "Ongeraho ibicuruzwa bikora kugira ngo ubone iyi shusho.",
                    "SHOP GUIDANCE" to "INAMA Z'UBUCURUZI", "Based on recorded stock movement from the last 14 days and current active stock." to "Ishingiye ku migendekere y'ububiko yanditswe mu minsi 14 ishize n'ububiko buhari ubu.",
                    "CUSTOMER DEMAND & MARKET OUTLOOK" to "IBITEGANYIJWE N'ISOKO",
                    "A 14-day estimate based on recorded sales over the last 30 days, or the demand you enter for a product. Market prices are entered manually; no live price feed is connected." to "Iteganyagihe ry'iminsi 14 rishingiye ku byagurishijwe mu minsi 30 ishize cyangwa ibyo winjije. Ibiciro byo ku isoko byandikwa n'umukoresha; nta makuru y'ibiciro ahita ava kuri internet.",
                    "Record product sales or enter expected customer demand in product details to create an outlook." to "Andika ibyagurishijwe cyangwa ibyo witeze ko abakiriya bazagura mu makuru y'igicuruzwa kugira ngo ubone iteganyagihe.",
                    "Estimated demand next 14 days" to "Ibiteganyijwe mu minsi 14 iri imbere", "available" to "bihari", "suggested restock" to "byakongerwa mu bubiko",
                    "Customer signal" to "Icyifuzo cy'abakiriya", "manager-entered expected demand" to "Icyifuzo cyinjijwe n'umuyobozi", "sales history: " to "Amateka y'igurisha: ",
                    "Action: demand may exceed current stock. Check supplier lead time and budget before ordering." to "Igikorwa: ibyifuzo bishobora kurenga ububiko buhari. Banza urebe igihe cyo kugeza ibicuruzwa n'ingengo mbere yo gutumiza.",
                    "Action: no recent sales were recorded. Ask customers before increasing this order." to "Igikorwa: nta gurisha riherutse kwandikwa. Baza abakiriya mbere yo kongera ibyo utumiza.",
                    "Action: stock appears sufficient for this estimate. Review again after recording sales." to "Igikorwa: ububiko busa n'ubuhagije kuri iri teganyagihe. Ongera ugenzure umaze kwandika ibyagurishijwe.",
                    "Warning: selling price is below the recorded unit cost; each sale may lose money." to "Icyitonderwa: igiciro cyo kugurisha kiri munsi y'ikiguzi kimwe; ushobora guhomba kuri buri gurisha.",
                    "Gross margin per unit" to "Inyungu mbumbe kuri kimwe", "Shop name" to "Izina ry'iduka", "This name appears in the fixed app header." to "Iri zina rigaragara ku mutwe uhoraho wa app.",
                    "Default minimum stock for new products" to "Umubare ntarengwa w'ububiko ku bicuruzwa bishya", "Each product can still use its own minimum in Edit details." to "Buri gicuruzwa gishobora kugira umubare wacyo muri Hindura amakuru.",
                    "CURRENT STOCKOUT" to "IBICURUZWA BYASHIZE MU BUBIKO", "No active products are currently at zero. Previous stockout events remain in the activity record below." to "Nta gicuruzwa gikora gifite umubare wa zeru. Ibyabaye mbere biracyaboneka mu mateka hepfo.",
                    "Suggested order" to "Ibyakongerwa mu bubiko", "RECENT STOCKOUT EVENTS" to "IBYABAYE VUBA BY'IBYASHIZE", "No stockout events are recorded yet. Record a sale that reaches zero to create one." to "Nta byabaye byanditswe. Andika igurisha rigera kuri zeru kugira ngo byandikwe.", "still at zero" to "biracyari zeru", "restocked since" to "byongewe mu bubiko nyuma",
                    "Your price is above observed market price by" to "Igiciro cyawe kiri hejuru y'icyo ku isoko ku mafaranga", "Your price is below observed market price by" to "Igiciro cyawe kiri munsi y'icyo ku isoko ku mafaranga",
                    "Your price matches the observed market price." to "Igiciro cyawe kingana n'icyagaragaye ku isoko.", "Observed market" to "Igiciro cyo ku isoko",
                    "Add an observed local market price in product details to compare pricing." to "Andika igiciro cyo ku isoko mu makuru y'igicuruzwa kugira ngo ugereranye ibiciro.",
                    "Planning estimate only. Confirm demand and local prices with customers and suppliers before purchasing." to "Ni iteganyagihe ryo gufasha igenamigambi gusa. Banza ugenzure ibyifuzo n'ibiciro ku bakiriya no ku batanga ibicuruzwa mbere yo kugura.",
                    "These are transparent business rules, not a trained machine-learning forecast. More complete sales records make the guidance more useful." to "Izi nama zishingiye ku mategeko agaragara y'ubucuruzi, si iteganyagihe ry'ubwenge buhangano bwatojwe. Andika neza ibyagurishijwe kugira ngo inama zirusheho gufasha.",
                    "No sales were recorded in the last 14 days. Record sales daily so reorder guidance can identify fast-moving products." to "Nta byagurishijwe byanditswe mu minsi 14 ishize. Andika ibyagurishijwe buri munsi kugira ngo umenye ibicuruzwa bigenda cyane.",
                    "Remove expired goods from sale and use Inventory → Write off to record the loss and correct stock counts." to "Kuramo ibicuruzwa byarengeje igihe mu byo kugurisha, ukoreshe Ububiko → Andika igihombo kugira ngo ubike igihombo kandi ukosore umubare.",
                    "Prioritize first-expiring items for sale using FIFO. Consider a safe, clearly marked markdown before expiry if your product rules allow it." to "Banza ugurishe ibicuruzwa bigiye kurangira mbere. Niba amategeko y'igicuruzwa abyemera, gabanya igiciro mu buryo bugaragara mbere y'uko kirangira.",
                    "Stock movement looks balanced in this period. Keep recording sales, purchases, and expenses to track the trend." to "Muri iki gihe, ububiko burasa n'aho buhagaze neza. Komeza kwandika ibyagurishijwe, ibyaguzwe n'ibindi byishyuwe.",
                    "Not set" to "Ntibyashyizweho", "Supplier cost" to "Igiciro cyo kugura", "Selling price" to "Igiciro cyo kugurisha",
                    "Observed market price RWF" to "Igiciro cyo ku isoko RWF", "Expected demand next 14 days" to "Ibyifuzo byitezwe mu minsi 14",
                    "Expected gross margin per unit" to "Inyungu iteganyijwe kuri kimwe", "On hand" to "Bihari", "Minimum" to "Nibura",
                    "Sold" to "Byagurishijwe", "sales" to "ibyagurishijwe", "gross profit" to "inyungu mbumbe",
                    "Remaining stock at cost" to "Agaciro k'ibisigaye ku giciro cyo kugura", "Suggested order" to "Umubare watumizwa",
                    "Restock stockout" to "Ongera ibicuruzwa byashize", "Hold expired item" to "Igicuruzwa cyarengeje igihe",
                    "Previous" to "Ibanjirije", "Next" to "Ikurikira",
                    "Recorded sales" to "Ibyagurishijwe", "Cost of goods sold" to "Ikiguzi cy'ibyagurishijwe", "Gross profit" to "Inyungu mbumbe",
                    "Operating expenses" to "Ibyishyuwe mu bucuruzi", "Expired / damaged stock loss" to "Igihombo cy'ibyangiritse cyangwa byarengeje igihe",
                    "Net profit / loss" to "Inyungu / igihombo rusange", "Purchases (cash out)" to "Ibyaguzwe (amafaranga yasohotse)",
                    "Net cash movement" to "Impinduka rusange y'amafaranga", "STOCK MOVEMENT BY UNIT" to "IMIGENDERE Y'UBUBIKO UKO BIPIMWA",
                    "Received" to "Byakiriwe", "Written off" to "Byakuwe mu bubiko",
                    "SALE" to "IGURISHA", "STOCK IN" to "BYINJIYE MU BUBIKO", "WRITTEN OFF" to "BYANDITSWE NK'IGIHOMBO",
                    "STOCK CORRECTION" to "IKOSORA RY'UBUBIKO", "PRODUCT UPDATED" to "IGICURUZWA CYAHINDUTSE",
                    "PRODUCT DEACTIVATED" to "IGICURUZWA CYAHAGARITSWE", "PRODUCT REACTIVATED" to "IGICURUZWA CYONGEYE GUKORA",
                    "sold" to "byagurishijwe", "received" to "byakiriwe", "cost" to "ikiguzi", "Quantity reached zero for" to "Umubare warangiye kuri",
                    "Use Restock stockout to record received stock." to "Koresha Ongera ububiko kugira ngo wandike ibicuruzwa byakiriwe.",
                    "expired/damaged · loss" to "byarengeje igihe/byangiritse · igihombo", "Inventory count corrected by" to "Umubare w'ububiko wakosoweho",
                    "Product details saved; previous unit cost was" to "Amakuru y'igicuruzwa yabitswe; igiciro cyari mbere ni",
                    "Hidden from active inventory; record retained" to "Cyahishwe ariko amakuru yagumishijwe", "Returned to active inventory" to "Cyagaruwe mu bicuruzwa bikora",
                    "Recorded sales today · live stock balance as of now" to "Ibyagurishijwe byanditswe uyu munsi · ububiko buhari ubu",
                    "No sales recorded today yet. Sales entered with Record sale will appear here." to "Nta gurisha ryanditswe uyu munsi. Ibyagurishijwe byanditswe bizagaragara hano.",
                    "Sold today" to "Byagurishijwe uyu munsi", "For a trustworthy close, count physical stock and record any difference in Edit details. This snapshot is based on entries made in the app." to "Kugira ngo usoze neza, bara ibicuruzwa biri mu bubiko wandike itandukaniro muri Hindura amakuru. Iyi mibare ishingiye ku byanditswe muri app.",
                    "Record operating expense" to "Andika ikiguzi cy'ubucuruzi", "Choose a day, month or year. Export saves a CSV file you can open in a spreadsheet." to "Hitamo umunsi, ukwezi cyangwa umwaka. Raporo ibikwa muri dosiye ya CSV ushobora gufungura muri spreadsheet.",
                    "Practice data changes inventory valuation but does not add sales or purchase transactions. Use for testing." to "Iby'igerageza bihindura agaciro k'ububiko ariko ntibyongeraho ibyagurishijwe cyangwa ibyaguzwe. Bikoreshe mu igerageza gusa.",
                    "Sample products already exist." to "Ibicuruzwa by'urugero birahari.", "sample products added." to "by'ibicuruzwa by'urugero byongeweho.",
                    "SMARTSTOCK RWANDA - BUSINESS REPORT" to "SMARTSTOCK RWANDA - RAPORO Y'UBUCURUZI", "Period" to "Igihe", "Generated" to "Yakozwe",
                    "Records included" to "Ibyanditswe birimo", "FINANCIAL SUMMARY" to "INCAMAKE Y'AMAFARANGA", "Sales revenue (RWF)" to "Amafaranga yinjijwe mu igurisha (RWF)",
                    "Cost of goods sold (RWF)" to "Ikiguzi cy'ibicuruzwa byagurishijwe (RWF)", "Gross profit (RWF)" to "Inyungu mbumbe (RWF)",
                    "Operating expenses (RWF)" to "Ibindi byishyuwe mu bucuruzi (RWF)", "Expense" to "Ikiguzi", "Expired/damaged stock write-off loss (RWF)" to "Igihombo cy'ibyangiritse cyangwa byarengeje igihe (RWF)",
                    "Net profit or loss (RWF)" to "Inyungu cyangwa igihombo rusange (RWF)", "Purchases paid (RWF)" to "Amafaranga yishyuwe ku byaguzwe (RWF)",
                    "Net cash movement (RWF)" to "Impinduka y'amafaranga (RWF)", "Item counts received (mixed units)" to "Umubare wakiriwe (ibipimo bitandukanye)",
                    "Item counts sold (mixed units)" to "Umubare wagurishijwe (ibipimo bitandukanye)", "Item counts written off (mixed units)" to "Umubare wanditswe nk'igihombo (ibipimo bitandukanye)",
                    "QUANTITY MOVEMENT BY UNIT" to "IMIGENDERE Y'UMUBARE UKO BIPIMWA", "Unit" to "Igipimo", "Starting capital (RWF)" to "Igishoro (RWF)",
                    "Current business value today (RWF)" to "Agaciro k'ubucuruzi uyu munsi (RWF)", "Change from starting capital today (RWF)" to "Impinduka uhereye ku gishoro (RWF)",
                    "MONTHLY BREAKDOWN" to "INCAMAKE YA BURI KWEZI", "DAILY BREAKDOWN" to "INCAMAKE YA BURI MUNSI", "Sales RWF" to "Ibyagurishijwe RWF",
                    "Write-off loss RWF" to "Igihombo cyanditswe RWF", "ACTIVITY LEDGER" to "IGITABO CY'IBIKORWA", "Date and time" to "Itariki n'isaha",
                    "Type" to "Ubwoko", "Product or note" to "Igicuruzwa cyangwa ibisobanuro", "Quantity" to "Umubare", "Amount RWF" to "Amafaranga RWF",
                    "Cost of goods RWF" to "Ikiguzi cy'ibicuruzwa RWF", "Sale" to "Igurisha", "Stock-in purchase" to "Ibyaguzwe byinjijwe mu bubiko",
                    "Expired/damaged stock write-off" to "Ibicuruzwa byangiritse byanditswe nk'igihombo", "Product reached zero stock" to "Ububiko bw'igicuruzwa bwashize",
                    "Stock count correction" to "Ikosora ry'umubare w'ububiko", "Product details edited" to "Amakuru y'igicuruzwa yahinduwe",
                    "Product deactivated" to "Igicuruzwa cyahagaritswe", "Product reactivated" to "Igicuruzwa cyongeye gukora",
                    "CURRENT STOCK SNAPSHOT (generated today; not historical)" to "UBUBIKO BUHARI (bwakozwe uyu munsi; si amateka)",
                    "Product" to "Igicuruzwa", "Supplier cost RWF" to "Igiciro cyo kugura RWF", "Selling price RWF" to "Igiciro cyo kugurisha RWF",
                    "Expiry" to "Itariki cyo kurangira", "Stock value RWF" to "Agaciro k'ububiko RWF", "Status" to "Imiterere",
                    "SHOP GUIDANCE - LAST 14 DAYS" to "INAMA Z'UBUCURUZI - IMINSI 14 ISHIZE", "Advice" to "Inama", "NOTE" to "ICYITONDERWA",
                    "This report includes only records entered in SmartStock. Profit is sales less cost of sold goods, operating expenses, and write-offs." to "Iyi raporo ikubiyemo gusa ibyanditswe muri SmartStock. Inyungu ni ibyagurishijwe ukuyemo ikiguzi, ibindi byishyuwe n'ibihombo by'ububiko.",
                    "No stock movement recorded in this period." to "Nta migendekere y'ububiko yanditswe muri iki gihe.", "ACTIVITY IN THIS PERIOD" to "IBIKORWA MURI IKI GIHE",
                    "No sales, purchases or expenses recorded for this period." to "Nta byagurishijwe, ibyaguzwe cyangwa ibindi byishyuwe byanditswe muri iki gihe.",
                    "LIVE STOCK SNAPSHOT · today" to "UBUBIKO BUHARI · uyu munsi",
                    "Report records:" to "Ibyanditswe muri raporo:", "Quantities are grouped by unit. Based on entries recorded in this app." to "Imibare itandukanijwe hakurikijwe ibipimo. Ishingiye ku byanditswe muri app.",
                    "Stock movement today" to "Imigendekere y'ububiko uyu munsi", "none recorded" to "nta cyanditswe", "Sales" to "Ibyagurishijwe", "P/L" to "Inyungu/Igihombo",
                    "Last stock-in" to "Iheruka kwinjira mu bubiko", "Archived from active sales; stock history is preserved." to "Cyahishwe mu bicuruzwa bigurishwa; amateka y'ububiko yaragumishijwe.",
                    "All products require an expiry date in YYYY-MM-DD format." to "Buri gicuruzwa kigomba kugira itariki cyo kurangiriraho mu buryo bwa YYYY-MM-DD.",
                    "A product with this name already exists. Edit that product instead." to "Igicuruzwa gifite iri zina kirahari. Hindura icyo gicuruzwa aho kongera ikindi.",
                    "Enter a valid expiry date as YYYY-MM-DD." to "Andika itariki nyayo yo kurangira mu buryo bwa YYYY-MM-DD.",
                    "Expiry date must be in the future (after today)." to "Itariki yo kurangira igomba kuba iri imbere y’uyu munsi.",
                    "Please complete the required fields and use a unique product name." to "Uzuza imyanya isabwa kandi ukoreshe izina ritandukanye n'ayandi.",
                    "Changing quantity records a stock-count correction in the activity book." to "Guhindura umubare byandikwa nk'ikosora mu gitabo cy'ibikorwa.",
                    "Total purchase" to "Igiteranyo cy'ibiguzi", "Sale total" to "Amafaranga yose y'igurisha", "estimated gross profit" to "inyungu mbumbe iteganyijwe",
                    "Recording the full available quantity will show this item as STOCKOUT." to "Kwandika ko umubare wose wagurishijwe bizerekana ko igicuruzwa CYASHIZE.",
                    "Write off expired stock" to "Andika igihombo cy'ibicuruzwa byarengeje igihe", "expired date" to "itariki cyarangiriyeho",
                    "Units to remove" to "Umubare wo gukuramo", "Recorded inventory loss" to "Igihombo cyanditswe mu bubiko",
                    "This lowers stock and profit. It does not reduce cash again because the purchase was already paid." to "Ibi bigabanya ububiko n'inyungu. Ntabwo bigabanya amafaranga kuko ikiguzi cyari cyarishyuwe.",
                    "Confirm write-off" to "Emeza igihombo", "Amount (RWF)" to "Amafaranga (RWF)", "Save" to "Bika", "Paid" to "Byishyuwe",
                    "This is today’s stock/capital snapshot, not a historical position for the selected report period." to "Iyi ni incamake y'ububiko n'igishoro by'uyu munsi, si amateka y'igihe wahisemo.",
                    "Choose a folder and tap Save to finish exporting the CSV report." to "Hitamo ububiko hanyuma ukande Bika kugira ngo urangize kubika raporo ya CSV.",
                    "Current business value" to "Agaciro k'ubucuruzi", "Deactivate product?" to "Hagarika iki gicuruzwa?", "Reactivate product?" to "Ongera utangize iki gicuruzwa?",
                    "This hides" to "Ibi bihisha", "from active inventory and prevents quick sales. Its product data, quantity, and history stay saved. Find it under" to "mu bicuruzwa bikora kandi bikabuza igurisha ryihuse. Amakuru, umubare n'amateka bigumaho. Gishakire muri",
                    "to reactivate it." to "kugira ngo wongere kugikoresha.", "This returns" to "Ibi bigarura", "to active inventory. Its saved quantity and history will be kept." to "mu bicuruzwa bikora. Umubare n'amateka byabitswe bizagumaho.",
                    "supplier not set" to "uteganya ibicuruzwa ntiyashyizweho"
                )
                "Kinyarwanda" -> mapOf(
                    "Home" to "Ahabanza", "Inventory" to "Ububiko", "Reports" to "Raporo", "More" to "Ibindi",
                    "Go to top" to "Jya hejuru", "Go to bottom" to "Jya hasi",
                    "IN STOCK" to "Birahari", "AVAILABLE" to "Birahari", "LOW STOCK" to "Ibisigaye ni bike",
                    "Low stock" to "Ibisigaye ni bike", "OUT OF STOCK" to "Byashize", "STOCKOUT" to "Byashize",
                    "Out of stock" to "Byashize", "INACTIVE" to "Bidakora", "EXPIRED" to "Byarengeje igihe",
                    "EXPIRED · HOLD" to "Byarengeje igihe · Ntibigurishe", "EXPIRED · INACTIVE" to "Byarengeje igihe · Bidakora",
                    "Rice" to "Umuceri", "Sugar" to "Isukari", "Beans" to "Ibishyimbo", "Cooking Oil" to "Amavuta yo guteka", "Soap" to "Isabune",
                    "pieces" to "Ibice", "boxes" to "Amakarito", "bottles" to "Amacupa", "packs" to "Amapaki",
                    "bags" to "Imifuka", "cans" to "Amabati", "jars" to "Ibibindi", "litres" to "Litiro",
                    "EXPIRING WITHIN 7 DAYS" to "BIZARANGIRA MU MINSI 7",
                    "STOCK PREDICTIONS" to "IBITEGANYIJWE KU BUBIKO",
                    "DEMAND FORECAST" to "ITEGANYAGIHE RY'IBIKENEWE",
                    "Expected demand · next 7 days" to "Ibiteganyijwe mu minsi 7 iri imbere",
                    "Forecast is calculated from recorded daily sales using linear regression. It is an estimate, not a guaranteed order quantity." to "Iteganyagihe rishingiye ku byagurishijwe buri munsi hakoreshejwe linear regression. Ni igereranya, si umubare w'ibicuruzwa ugomba kugurwa byanze bikunze.",
                    "PRODUCTS ANALYSED" to "IBICURUZWA BYASUZUMWE",
                    "EXPIRING ≤ 30 DAYS" to "BIZARANGIRA MU MINSI 30",
                    "Linear regression estimates demand for the next 7 days using each product's daily sales over the last 14 days. Record sales regularly to improve the estimate." to "Linear regression igereranya ibikenewe mu minsi 7 hashingiwe ku byagurishijwe buri munsi mu minsi 14 ishize. Komeza kwandika ibyagurishijwe kugira ngo igereranya rirusheho kuba ryiza.",
                    "No prediction data" to "Nta makuru ahagije yo guteganya",
                    "Add active products and record sales to generate demand predictions." to "Ongeramo ibicuruzwa bikora kandi wandike ibyagurishijwe kugira ngo ubone ibiteganyijwe.",
                    "14-day sales history and 7-day linear regression forecast" to "Amateka y'ibyagurishijwe mu minsi 14 n'iteganyagihe ry'iminsi 7 rya linear regression",
                    "Recorded sales" to "Ibyagurishijwe byanditswe", "Predicted demand" to "Ibikenewe biteganyijwe",
                    "Current quantity" to "Umubare uhari", "estimated 7-day demand" to "ibikenewe biteganyijwe mu minsi 7",
                    "URGENT: expired stock. Do not sell; remove it from sale and record a write-off." to "IHUTIRWA: ibicuruzwa byarengeje igihe. Ntubigure; bikure mu bicuruzwa bigurishwa kandi wandike igihombo.",
                    "EXPIRY ADVICE: " to "INAMA KU ITARIKI YO KURANGIRA: ",
                    "days remaining. Prioritize this batch for sale before its expiry; do not sell after the expiry date." to "iminsi isigaye. Banza kugurisha ibi bicuruzwa mbere y'uko birangira; ntubigure igihe byarengeje.",
                    "STOCKOUT ADVICE: check customer demand and supplier lead time before restocking." to "INAMA: ububiko bwashize. Banza urebe ibyo abakiriya bakeneye n'igihe utanga ibicuruzwa azamara.",
                    "LOW-STOCK ADVICE: reorder soon if demand is continuing. Check the purchasing budget and supplier lead time." to "INAMA: ububiko buri hasi. Ongera utegeke niba bikomeje gukenerwa; banza urebe ingengo y'imari n'igihe utanga ibicuruzwa azamara.",
                    "DEMAND ADVICE: predicted demand is higher than current stock. Consider ordering about" to "INAMA: ibikenewe biteganyijwe biruta ububiko buhari. Tekereza gutumiza hafi ya",
                    "STOCK ADVICE: current quantity appears sufficient for the estimated demand. Review after new sales." to "INAMA: ububiko buhari bushobora guhaza ibikenewe biteganyijwe. Ongera ubisuzume nyuma yo kwandika ibindi byagurishijwe.",
                    "Limited sales history: this estimate is preliminary. Record more sales for a more useful trend." to "Amateka y'ibyagurishijwe ni make: iri gereranya riracyari irya mbere. Andika ibindi byagurishijwe kugira ngo ubone ibisubizo byizewe kurushaho.",
                    "PRIORITY ACTIONS" to "IBIKORWA BYIHUTIRWA",
                    "No low-stock or near-expiry products need attention right now." to "Nta bicuruzwa biri hasi mu bubiko cyangwa bigiye kurangira bisaba kwitabwaho ubu.",
                    "low stock" to "ububiko buri hasi", "Review demand and reorder if needed." to "Suzuma ibikenewe wongere utegeke niba bikenewe.",
                    "days to expiry. Use FIFO and do not sell after expiry." to "iminsi isigaye ngo birangire. Banza ugurishe ibyinjiye mbere kandi ntugurishe ibyarangiye.",
                    "Planning support only: linear regression uses recorded sales, not external market data. Confirm orders with customers, suppliers and your budget." to "Ni ubufasha mu igenamigambi gusa: linear regression ikoresha ibyagurishijwe byanditswe, si amakuru yo ku isoko. Emeza ibyo utegeka ubaze abakiriya, abatanga ibicuruzwa kandi urebe ingengo y'imari.",

                    "Shop overview" to "Incamake y'ubucuruzi", "Products and stock" to "Ibicuruzwa n'ububiko",
                    "Business reports" to "Raporo z'ubucuruzi", "Business tools" to "Ibikoresho by'ubucuruzi",
                    "PRODUCTS" to "IBICURUZWA", "IN STOCK" to "BIHARI", "STOCKOUT" to "BYASHIZE", "RESTOCK" to "KONGERA",
                    "Products" to "Ibicuruzwa", "Add product" to "Ongeraho igicuruzwa", "All" to "Byose", "Available" to "Bihari",
                    "Stockout" to "Byashize", "Restock" to "Kongera ububiko", "New stock" to "Ibishya", "Expiring" to "Bigiye kurangira", "Inactive" to "Bidakora",
                    "PROFIT & LOSS · TODAY" to "INYUNGU N'IGIHOMBO · UYU MUNSI", "BUSINESS SETTINGS" to "IBYO GUHINDURA MU BUCURUZI",
                    "APP LANGUAGE" to "URURIMI RW'APP", "SAMPLE INVENTORY" to "IBICURUZWA BY'URUGERO",
                    "Add sample products" to "Ongeraho ibicuruzwa by'urugero", "Save this report as CSV" to "Bika iyi raporo muri CSV",
                    "CURRENT BUSINESS VALUE" to "AGACIRO K'UBUCURUZI", "URGENT SHOP ALERTS" to "IBIBAZO BYIHUTIRWA",
                    "TODAY'S SALES & CLOSING STOCK" to "IBYAGURISHIJWE N'UBUBIKO BUSIGAYE UYU MUNSI", "Record sale" to "Andika igicuruzwa cyagurishijwe",
                    "Edit details" to "Hindura amakuru", "Reactivate" to "Ongera ukore", "Deactivate" to "Hagarika",
                    "Starting capital" to "Igishoro", "Update starting capital" to "Hindura igishoro", "Purchasing budget" to "Ingengo yo kugura",
                    "Update purchasing budget" to "Hindura ingengo yo kugura", "ACTIVITY BOOK" to "IGITABO CY'IBIKORWA", "records" to "ibyanditswe",
                    "Save product" to "Bika igicuruzwa", "Save changes" to "Bika impinduka", "Cancel" to "Hagarika",
                    "Product name" to "Izina ry'igicuruzwa", "Supplier / seller" to "Utanga ibicuruzwa / umucuruzi",
                    "Quantity on hand" to "Umubare uhari", "Minimum stock" to "Umubare ntarengwa w'ububiko",
                    "Supplier unit cost (RWF)" to "Igiciro cyo kugura kimwe (RWF)", "Selling price (RWF)" to "Igiciro cyo kugurisha (RWF)",
                    "Observed local market price / unit (RWF, optional)" to "Igiciro kigaragara ku isoko hafi / kimwe (RWF, si ngombwa)",
                    "Expected customer demand / next 14 days (optional)" to "Ibiteganyijwe kugurwa mu minsi 14 iri imbere (si ngombwa)",
                    "Expiry date YYYY-MM-DD" to "Itariki yo kurangira YYYY-MM-DD", "Stock unit" to "Igipimo cy'ububiko",
                    "Save sale" to "Bika igurisha", "Record stock-in" to "Bika ibyinjiye mu bubiko",
                    "Stock in" to "Kwinjiza mu bubiko", "Quantity received" to "Umubare wakiriwe", "Quantity sold" to "Umubare wagurishijwe",
                    "Actual unit cost (RWF)" to "Igiciro nyacyo cyo kugura kimwe (RWF)", "Actual selling price per unit (RWF)" to "Igiciro nyacyo cyo kugurisha kimwe (RWF)",
                    "Cash" to "Amafaranga", "Inventory at cost" to "Agaciro k'ibicuruzwa ku giciro cyo kubigura", "Edit" to "Hindura",
                    "Sales today" to "Ibyagurishijwe uyu munsi", "Expired stock written off" to "Ibicuruzwa byarengeje igihe byakuwe mu bubiko",
                    "Profit / loss today" to "Inyungu / igihombo uyu munsi", "All-time profit / loss" to "Inyungu / igihombo kugeza ubu",
                    "Stock purchases today (cash flow)" to "Ibyaguzwe uyu munsi (amafaranga yasohotse)",
                    "Profit = sales − cost of sold goods − entered expenses." to "Inyungu = ibyagurishijwe − ikiguzi cyo kubigura − ibindi byishyuwe.",
                    "Check these items before selling or placing a new order." to "Banza ugenzure ibi bicuruzwa mbere yo kubigurisha cyangwa kongera kubitumiza.",
                    "REMOVE EXPIRED STOCK" to "KURAMO IBYARENGEJE IGIHE", "EXPIRING WITHIN 7 DAYS" to "BIZARANGIRA MU MINSI 7",
                    "RESTOCK WATCH" to "KURIKIRANA UBUBIKO BUKENEYE KONGERWA", "EXPIRY WATCH" to "KURIKIRANA IGIHE CYO KURANGIRA",
                    "All products are above minimum stock." to "Ibicuruzwa byose birenze umubare muto wagenwe.", "Nothing expires within 30 days." to "Nta gicuruzwa kizashira mu minsi 30.",
                    "EXPIRED STOCK · write off to remove from inventory" to "IBYARENGEJE IGIHE · andika igihombo ubikure mu bubiko", "Write off" to "Andika igihombo",
                    "Supplier" to "Utanga ibicuruzwa", "low" to "bike", "loss" to "igihombo",
                    "Sales, stock received and business expenses, newest first" to "Ibyagurishijwe, ibyinjiye mu bubiko n'ibindi byishyuwe, bishya mbere",
                    "No activity yet. Use Record sale, Stock in, or Record operating expense to start the book." to "Nta gikorwa kirandikwa. Koresha Andika igurisha, Kwinjiza mu bubiko cyangwa Andika ikiguzi cy'ubucuruzi.",
                    "Closing stock now" to "Ububiko busigaye ubu", "at cost" to "ku giciro cyo kugura",
                    "Add products to see the closing stock list." to "Ongeraho ibicuruzwa kugira ngo ubone urutonde rw'ibisigaye.",
                    "Operating expense" to "Ikiguzi cy'ubucuruzi", "Amount paid (RWF)" to "Amafaranga yishyuwe (RWF)",
                    "Choose a business cost" to "Hitamo ubwoko bw'ikiguzi",
                    "English" to "Icyongereza", "Kinyarwanda" to "Ikinyarwanda", "French" to "Igifaransa",
                    "Manpower" to "Abakozi", "Electricity" to "Amashanyarazi", "Security" to "Umutekano", "Rent" to "Ubukode",
                    "Transport" to "Ubwikorezi", "Maintenance" to "Gusana", "Communication" to "Itumanaho", "Other" to "Ikindi",
                    "Details (optional)" to "Ibisobanuro (si ngombwa)", "Describe expense" to "Sobanura ikiguzi", "Save expense" to "Bika ikiguzi",
                    "Edit product" to "Hindura igicuruzwa", "INACTIVE" to "NTIGIKORA", "EXPIRED · HOLD" to "CYARARENGEJE · NTUGURISHE",
                    "BUSINESS REPORTS" to "RAPORO Z'UBUCURUZI",
                    "OUT OF STOCK" to "CYASHIZE", "LOW STOCK" to "KIRI KUJYA MURI NKEYA", "AVAILABLE" to "KIRAHARI",
                    "Low stock" to "Ububiko buke", "Out of stock" to "Byashize", "Expired" to "Byarengeje igihe",
                    "LIVE PRODUCT MIX" to "IMITERERE Y'IBICURUZWA", "Share of active product types by stock status" to "Ijanisha ry'ibicuruzwa bikora ukurikije uko ububiko buhagaze",
                    "Add active products to see this chart." to "Ongeraho ibicuruzwa bikora kugira ngo ubone iyi shusho.",
                    "SHOP GUIDANCE" to "INAMA Z'UBUCURUZI", "Based on recorded stock movement from the last 14 days and current active stock." to "Ishingiye ku migendekere y'ububiko yanditswe mu minsi 14 ishize n'ububiko buhari ubu.",
                    "CUSTOMER DEMAND & MARKET OUTLOOK" to "IBITEGANYIJWE N'ISOKO",
                    "A 14-day estimate based on recorded sales over the last 30 days, or the demand you enter for a product. Market prices are entered manually; no live price feed is connected." to "Iteganyagihe ry'iminsi 14 rishingiye ku byagurishijwe mu minsi 30 ishize cyangwa ibyo winjije. Ibiciro byo ku isoko byandikwa n'umukoresha; nta makuru y'ibiciro ahita ava kuri internet.",
                    "Record product sales or enter expected customer demand in product details to create an outlook." to "Andika ibyagurishijwe cyangwa ibyo witeze ko abakiriya bazagura mu makuru y'igicuruzwa kugira ngo ubone iteganyagihe.",
                    "Estimated demand next 14 days" to "Ibiteganyijwe mu minsi 14 iri imbere", "available" to "bihari", "suggested restock" to "byakongerwa mu bubiko",
                    "Customer signal" to "Icyifuzo cy'abakiriya", "manager-entered expected demand" to "Icyifuzo cyinjijwe n'umuyobozi", "sales history: " to "Amateka y'igurisha: ",
                    "Action: demand may exceed current stock. Check supplier lead time and budget before ordering." to "Igikorwa: ibyifuzo bishobora kurenga ububiko buhari. Banza urebe igihe cyo kugeza ibicuruzwa n'ingengo mbere yo gutumiza.",
                    "Action: no recent sales were recorded. Ask customers before increasing this order." to "Igikorwa: nta gurisha riherutse kwandikwa. Baza abakiriya mbere yo kongera ibyo utumiza.",
                    "Action: stock appears sufficient for this estimate. Review again after recording sales." to "Igikorwa: ububiko busa n'ubuhagije kuri iri teganyagihe. Ongera ugenzure umaze kwandika ibyagurishijwe.",
                    "Warning: selling price is below the recorded unit cost; each sale may lose money." to "Icyitonderwa: igiciro cyo kugurisha kiri munsi y'ikiguzi kimwe; ushobora guhomba kuri buri gurisha.",
                    "Gross margin per unit" to "Inyungu mbumbe kuri kimwe", "Shop name" to "Izina ry'iduka", "This name appears in the fixed app header." to "Iri zina rigaragara ku mutwe uhoraho wa app.",
                    "Default minimum stock for new products" to "Umubare ntarengwa w'ububiko ku bicuruzwa bishya", "Each product can still use its own minimum in Edit details." to "Buri gicuruzwa gishobora kugira umubare wacyo muri Hindura amakuru.",
                    "CURRENT STOCKOUT" to "IBICURUZWA BYASHIZE MU BUBIKO", "No active products are currently at zero. Previous stockout events remain in the activity record below." to "Nta gicuruzwa gikora gifite umubare wa zeru. Ibyabaye mbere biracyaboneka mu mateka hepfo.",
                    "Suggested order" to "Ibyakongerwa mu bubiko", "RECENT STOCKOUT EVENTS" to "IBYABAYE VUBA BY'IBYASHIZE", "No stockout events are recorded yet. Record a sale that reaches zero to create one." to "Nta byabaye byanditswe. Andika igurisha rigera kuri zeru kugira ngo byandikwe.", "still at zero" to "biracyari zeru", "restocked since" to "byongewe mu bubiko nyuma",
                    "Your price is above observed market price by" to "Igiciro cyawe kiri hejuru y'icyo ku isoko ku mafaranga", "Your price is below observed market price by" to "Igiciro cyawe kiri munsi y'icyo ku isoko ku mafaranga",
                    "Your price matches the observed market price." to "Igiciro cyawe kingana n'icyagaragaye ku isoko.", "Observed market" to "Igiciro cyo ku isoko",
                    "Add an observed local market price in product details to compare pricing." to "Andika igiciro cyo ku isoko mu makuru y'igicuruzwa kugira ngo ugereranye ibiciro.",
                    "Planning estimate only. Confirm demand and local prices with customers and suppliers before purchasing." to "Ni iteganyagihe ryo gufasha igenamigambi gusa. Banza ugenzure ibyifuzo n'ibiciro ku bakiriya no ku batanga ibicuruzwa mbere yo kugura.",
                    "These are transparent business rules, not a trained machine-learning forecast. More complete sales records make the guidance more useful." to "Izi nama zishingiye ku mategeko agaragara y'ubucuruzi, si iteganyagihe ry'ubwenge buhangano bwatojwe. Andika neza ibyagurishijwe kugira ngo inama zirusheho gufasha.",
                    "No sales were recorded in the last 14 days. Record sales daily so reorder guidance can identify fast-moving products." to "Nta byagurishijwe byanditswe mu minsi 14 ishize. Andika ibyagurishijwe buri munsi kugira ngo umenye ibicuruzwa bigenda cyane.",
                    "Remove expired goods from sale and use Inventory → Write off to record the loss and correct stock counts." to "Kuramo ibicuruzwa byarengeje igihe mu byo kugurisha, ukoreshe Ububiko → Andika igihombo kugira ngo ubike igihombo kandi ukosore umubare.",
                    "Prioritize first-expiring items for sale using FIFO. Consider a safe, clearly marked markdown before expiry if your product rules allow it." to "Banza ugurishe ibicuruzwa bigiye kurangira mbere. Niba amategeko y'igicuruzwa abyemera, gabanya igiciro mu buryo bugaragara mbere y'uko kirangira.",
                    "Stock movement looks balanced in this period. Keep recording sales, purchases, and expenses to track the trend." to "Muri iki gihe, ububiko burasa n'aho buhagaze neza. Komeza kwandika ibyagurishijwe, ibyaguzwe n'ibindi byishyuwe.",
                    "Not set" to "Ntibyashyizweho", "Supplier cost" to "Igiciro cyo kugura", "Selling price" to "Igiciro cyo kugurisha",
                    "Observed market price RWF" to "Igiciro cyo ku isoko RWF", "Expected demand next 14 days" to "Ibyifuzo byitezwe mu minsi 14",
                    "Expected gross margin per unit" to "Inyungu iteganyijwe kuri kimwe", "On hand" to "Bihari", "Minimum" to "Nibura",
                    "Sold" to "Byagurishijwe", "sales" to "ibyagurishijwe", "gross profit" to "inyungu mbumbe",
                    "Remaining stock at cost" to "Agaciro k'ibisigaye ku giciro cyo kugura", "Suggested order" to "Umubare watumizwa",
                    "Restock stockout" to "Ongera ibicuruzwa byashize", "Hold expired item" to "Igicuruzwa cyarengeje igihe",
                    "Previous" to "Ibanjirije", "Next" to "Ikurikira",
                    "Recorded sales" to "Ibyagurishijwe", "Cost of goods sold" to "Ikiguzi cy'ibyagurishijwe", "Gross profit" to "Inyungu mbumbe",
                    "Operating expenses" to "Ibyishyuwe mu bucuruzi", "Expired / damaged stock loss" to "Igihombo cy'ibyangiritse cyangwa byarengeje igihe",
                    "Net profit / loss" to "Inyungu / igihombo rusange", "Purchases (cash out)" to "Ibyaguzwe (amafaranga yasohotse)",
                    "Net cash movement" to "Impinduka rusange y'amafaranga", "STOCK MOVEMENT BY UNIT" to "IMIGENDERE Y'UBUBIKO UKO BIPIMWA",
                    "Received" to "Byakiriwe", "Written off" to "Byakuwe mu bubiko",
                    "SALE" to "IGURISHA", "STOCK IN" to "BYINJIYE MU BUBIKO", "WRITTEN OFF" to "BYANDITSWE NK'IGIHOMBO",
                    "STOCK CORRECTION" to "IKOSORA RY'UBUBIKO", "PRODUCT UPDATED" to "IGICURUZWA CYAHINDUTSE",
                    "PRODUCT DEACTIVATED" to "IGICURUZWA CYAHAGARITSWE", "PRODUCT REACTIVATED" to "IGICURUZWA CYONGEYE GUKORA",
                    "sold" to "byagurishijwe", "received" to "byakiriwe", "cost" to "ikiguzi", "Quantity reached zero for" to "Umubare warangiye kuri",
                    "Use Restock stockout to record received stock." to "Koresha Ongera ububiko kugira ngo wandike ibicuruzwa byakiriwe.",
                    "expired/damaged · loss" to "byarengeje igihe/byangiritse · igihombo", "Inventory count corrected by" to "Umubare w'ububiko wakosoweho",
                    "Product details saved; previous unit cost was" to "Amakuru y'igicuruzwa yabitswe; igiciro cyari mbere ni",
                    "Hidden from active inventory; record retained" to "Cyahishwe ariko amakuru yagumishijwe", "Returned to active inventory" to "Cyagaruwe mu bicuruzwa bikora",
                    "Recorded sales today · live stock balance as of now" to "Ibyagurishijwe byanditswe uyu munsi · ububiko buhari ubu",
                    "No sales recorded today yet. Sales entered with Record sale will appear here." to "Nta gurisha ryanditswe uyu munsi. Ibyagurishijwe byanditswe bizagaragara hano.",
                    "Sold today" to "Byagurishijwe uyu munsi", "For a trustworthy close, count physical stock and record any difference in Edit details. This snapshot is based on entries made in the app." to "Kugira ngo usoze neza, bara ibicuruzwa biri mu bubiko wandike itandukaniro muri Hindura amakuru. Iyi mibare ishingiye ku byanditswe muri app.",
                    "Record operating expense" to "Andika ikiguzi cy'ubucuruzi", "Choose a day, month or year. Export saves a CSV file you can open in a spreadsheet." to "Hitamo umunsi, ukwezi cyangwa umwaka. Raporo ibikwa muri dosiye ya CSV ushobora gufungura muri spreadsheet.",
                    "Practice data changes inventory valuation but does not add sales or purchase transactions. Use for testing." to "Iby'igerageza bihindura agaciro k'ububiko ariko ntibyongeraho ibyagurishijwe cyangwa ibyaguzwe. Bikoreshe mu igerageza gusa.",
                    "Sample products already exist." to "Ibicuruzwa by'urugero birahari.", "sample products added." to "by'ibicuruzwa by'urugero byongeweho.",
                    "SMARTSTOCK RWANDA - BUSINESS REPORT" to "SMARTSTOCK RWANDA - RAPORO Y'UBUCURUZI", "Period" to "Igihe", "Generated" to "Yakozwe",
                    "Records included" to "Ibyanditswe birimo", "FINANCIAL SUMMARY" to "INCAMAKE Y'AMAFARANGA", "Sales revenue (RWF)" to "Amafaranga yinjijwe mu igurisha (RWF)",
                    "Cost of goods sold (RWF)" to "Ikiguzi cy'ibicuruzwa byagurishijwe (RWF)", "Gross profit (RWF)" to "Inyungu mbumbe (RWF)",
                    "Operating expenses (RWF)" to "Ibindi byishyuwe mu bucuruzi (RWF)", "Expense" to "Ikiguzi", "Expired/damaged stock write-off loss (RWF)" to "Igihombo cy'ibyangiritse cyangwa byarengeje igihe (RWF)",
                    "Net profit or loss (RWF)" to "Inyungu cyangwa igihombo rusange (RWF)", "Purchases paid (RWF)" to "Amafaranga yishyuwe ku byaguzwe (RWF)",
                    "Net cash movement (RWF)" to "Impinduka y'amafaranga (RWF)", "Item counts received (mixed units)" to "Umubare wakiriwe (ibipimo bitandukanye)",
                    "Item counts sold (mixed units)" to "Umubare wagurishijwe (ibipimo bitandukanye)", "Item counts written off (mixed units)" to "Umubare wanditswe nk'igihombo (ibipimo bitandukanye)",
                    "QUANTITY MOVEMENT BY UNIT" to "IMIGENDERE Y'UMUBARE UKO BIPIMWA", "Unit" to "Igipimo", "Starting capital (RWF)" to "Igishoro (RWF)",
                    "Current business value today (RWF)" to "Agaciro k'ubucuruzi uyu munsi (RWF)", "Change from starting capital today (RWF)" to "Impinduka uhereye ku gishoro (RWF)",
                    "MONTHLY BREAKDOWN" to "INCAMAKE YA BURI KWEZI", "DAILY BREAKDOWN" to "INCAMAKE YA BURI MUNSI", "Sales RWF" to "Ibyagurishijwe RWF",
                    "Write-off loss RWF" to "Igihombo cyanditswe RWF", "ACTIVITY LEDGER" to "IGITABO CY'IBIKORWA", "Date and time" to "Itariki n'isaha",
                    "Type" to "Ubwoko", "Product or note" to "Igicuruzwa cyangwa ibisobanuro", "Quantity" to "Umubare", "Amount RWF" to "Amafaranga RWF",
                    "Cost of goods RWF" to "Ikiguzi cy'ibicuruzwa RWF", "Sale" to "Igurisha", "Stock-in purchase" to "Ibyaguzwe byinjijwe mu bubiko",
                    "Expired/damaged stock write-off" to "Ibicuruzwa byangiritse byanditswe nk'igihombo", "Product reached zero stock" to "Ububiko bw'igicuruzwa bwashize",
                    "Stock count correction" to "Ikosora ry'umubare w'ububiko", "Product details edited" to "Amakuru y'igicuruzwa yahinduwe",
                    "Product deactivated" to "Igicuruzwa cyahagaritswe", "Product reactivated" to "Igicuruzwa cyongeye gukora",
                    "CURRENT STOCK SNAPSHOT (generated today; not historical)" to "UBUBIKO BUHARI (bwakozwe uyu munsi; si amateka)",
                    "Product" to "Igicuruzwa", "Supplier cost RWF" to "Igiciro cyo kugura RWF", "Selling price RWF" to "Igiciro cyo kugurisha RWF",
                    "Expiry" to "Itariki cyo kurangira", "Stock value RWF" to "Agaciro k'ububiko RWF", "Status" to "Imiterere",
                    "SHOP GUIDANCE - LAST 14 DAYS" to "INAMA Z'UBUCURUZI - IMINSI 14 ISHIZE", "Advice" to "Inama", "NOTE" to "ICYITONDERWA",
                    "This report includes only records entered in SmartStock. Profit is sales less cost of sold goods, operating expenses, and write-offs." to "Iyi raporo ikubiyemo gusa ibyanditswe muri SmartStock. Inyungu ni ibyagurishijwe ukuyemo ikiguzi, ibindi byishyuwe n'ibihombo by'ububiko.",
                    "No stock movement recorded in this period." to "Nta migendekere y'ububiko yanditswe muri iki gihe.", "ACTIVITY IN THIS PERIOD" to "IBIKORWA MURI IKI GIHE",
                    "No sales, purchases or expenses recorded for this period." to "Nta byagurishijwe, ibyaguzwe cyangwa ibindi byishyuwe byanditswe muri iki gihe.",
                    "LIVE STOCK SNAPSHOT · today" to "UBUBIKO BUHARI · uyu munsi",
                    "Report records:" to "Ibyanditswe muri raporo:", "Quantities are grouped by unit. Based on entries recorded in this app." to "Imibare itandukanijwe hakurikijwe ibipimo. Ishingiye ku byanditswe muri app.",
                    "Stock movement today" to "Imigendekere y'ububiko uyu munsi", "none recorded" to "nta cyanditswe", "Sales" to "Ibyagurishijwe", "P/L" to "Inyungu/Igihombo",
                    "Last stock-in" to "Iheruka kwinjira mu bubiko", "Archived from active sales; stock history is preserved." to "Cyahishwe mu bicuruzwa bigurishwa; amateka y'ububiko yaragumishijwe.",
                    "All products require an expiry date in YYYY-MM-DD format." to "Buri gicuruzwa kigomba kugira itariki cyo kurangiriraho mu buryo bwa YYYY-MM-DD.",
                    "A product with this name already exists. Edit that product instead." to "Igicuruzwa gifite iri zina kirahari. Hindura icyo gicuruzwa aho kongera ikindi.",
                    "Enter a valid expiry date as YYYY-MM-DD." to "Andika itariki nyayo yo kurangira mu buryo bwa YYYY-MM-DD.",
                    "Expiry date must be in the future (after today)." to "Itariki yo kurangira igomba kuba iri imbere y’uyu munsi.",
                    "Please complete the required fields and use a unique product name." to "Uzuza imyanya isabwa kandi ukoreshe izina ritandukanye n'ayandi.",
                    "Changing quantity records a stock-count correction in the activity book." to "Guhindura umubare byandikwa nk'ikosora mu gitabo cy'ibikorwa.",
                    "Total purchase" to "Igiteranyo cy'ibiguzi", "Sale total" to "Amafaranga yose y'igurisha", "estimated gross profit" to "inyungu mbumbe iteganyijwe",
                    "Recording the full available quantity will show this item as STOCKOUT." to "Kwandika ko umubare wose wagurishijwe bizerekana ko igicuruzwa CYASHIZE.",
                    "Write off expired stock" to "Andika igihombo cy'ibicuruzwa byarengeje igihe", "expired date" to "itariki cyarangiriyeho",
                    "Units to remove" to "Umubare wo gukuramo", "Recorded inventory loss" to "Igihombo cyanditswe mu bubiko",
                    "This lowers stock and profit. It does not reduce cash again because the purchase was already paid." to "Ibi bigabanya ububiko n'inyungu. Ntabwo bigabanya amafaranga kuko ikiguzi cyari cyarishyuwe.",
                    "Confirm write-off" to "Emeza igihombo", "Amount (RWF)" to "Amafaranga (RWF)", "Save" to "Bika", "Paid" to "Byishyuwe",
                    "This is today’s stock/capital snapshot, not a historical position for the selected report period." to "Iyi ni incamake y'ububiko n'igishoro by'uyu munsi, si amateka y'igihe wahisemo.",
                    "Choose a folder and tap Save to finish exporting the CSV report." to "Hitamo ububiko hanyuma ukande Bika kugira ngo urangize kubika raporo ya CSV.",
                    "Current business value" to "Agaciro k'ubucuruzi", "Deactivate product?" to "Hagarika iki gicuruzwa?", "Reactivate product?" to "Ongera utangize iki gicuruzwa?",
                    "This hides" to "Ibi bihisha", "from active inventory and prevents quick sales. Its product data, quantity, and history stay saved. Find it under" to "mu bicuruzwa bikora kandi bikabuza igurisha ryihuse. Amakuru, umubare n'amateka bigumaho. Gishakire muri",
                    "to reactivate it." to "kugira ngo wongere kugikoresha.", "This returns" to "Ibi bigarura", "to active inventory. Its saved quantity and history will be kept." to "mu bicuruzwa bikora. Umubare n'amateka byabitswe bizagumaho.",
                    "7-day demand" to "ibikenewe mu minsi 7",
                    "Actions" to "Ibikorwa",
                    "Available products" to "Ibicuruzwa bihari",
                    "Available units" to "Umubare w'ibicuruzwa bihari",
                    "Buying price" to "Igiciro cyo kugura",
                    "DAILY INCOME · PROFIT & LOSS" to "AMAFARANGA YINJIYE · INYUNGU N'IGIHOMBO",
                    "EXPIRED ITEMS" to "IBYARENGEJE IGIHE",
                    "Enter product name" to "Andika izina ry'igicuruzwa",
                    "Expires" to "Birangira",
                    "Expiry date" to "Itariki yo kurangira",
                    "Hide" to "Hisha",
                    "INVENTORY TRANSACTION HISTORY" to "AMATEKA Y'IBIKORWA BY'UBUBIKO",
                    "Linear regression" to "Linear regression",
                    "NEXT" to "KOMEZA",
                    "OVERVIEW" to "INCAMAKE",
                    "PREDICTION RECOMMENDATIONS" to "INAMA ZISHINGIYE KU BITEGANYIJWE",
                    "PRODUCT STOCK SUMMARY" to "INCAMAKE Y'UBUBIKO BW'IBICURUZWA",
                    "Product status" to "Imiterere y'igicuruzwa",
                    "Restore" to "Subizaho",
                    "STOCK MOVEMENT" to "IMIGENDekere Y'UBUBIKO",
                    "STOCK OUT" to "IBYAVUYE MU BUBIKO",
                    "STOCK VALUE · COST" to "AGACIRO K'UBUBIKO · IKIGUZI",
                    "Sales income today" to "Amafaranga y'ibyagurishijwe uyu munsi",
                    "Search products in stock" to "Shakisha ibicuruzwa biri mu bubiko",
                    "See all" to "Reba byose",
                    "Sell" to "Gurisha",
                    "Stock in / Add product" to "Injiza mu bubiko / Ongeraho igicuruzwa",
                    "Stock out / Sell" to "Kuramo mu bubiko / Gurisha",
                    "TOTAL PRODUCTS" to "IBICURUZWA BYOSE",
                    "All products require an expiry date in YYYY-MM-DD format." to "Buri gicuruzwa kigomba kugira itariki cyo kurangiriraho mu buryo bwa YYYY-MM-DD.",
                    "Expiry date YYYY-MM-DD" to "Itariki yo kurangira YYYY-MM-DD",
                    "Enter a valid expiry date as YYYY-MM-DD." to "Andika itariki nyayo yo kurangira mu buryo bwa YYYY-MM-DD.",
                    "Expiry date must be in the future (after today)." to "Itariki yo kurangira igomba kuba iri imbere y’uyu munsi.",
                    "STOCK VALUE AT COST" to "Agaciro k'ububiko ku giciro cyo kugura",
                    "Current quantity multiplied by buying cost" to "Umubare uri mu bubiko wikubye n'igiciro cyo kugura",
                    "EXPIRED PRODUCTS AND ESTIMATED LOSS" to "IBICURUZWA BYARENGEJE IGIHE N'IGIHOMBO GITEGANYIJWE",
                    "Estimated expired-stock loss. Write off the product in Inventory to record it in profit and loss." to "Iki ni igihombo giteganyijwe. Andika igihombo cy'igicuruzwa mu Bubiko kugira ngo kigaragare mu nyungu n'igihombo.",
                    "Write-off loss by product" to "Igihombo cyanditswe kuri buri gicuruzwa",
                    "Go to top" to "Jya hejuru",
                    "Go to bottom" to "Jya hasi",
                    "This week" to "Iki cyumweru",
                    "Today" to "Uyu munsi",
                    "Welcome to your smart shop manager" to "Ikaze muri porogaramu icunga iduka ryawe",
                    "days" to "iminsi",
                    "products" to "ibicuruzwa",
                    "units received" to "ibice byakiriwe",
                    "units sold" to "ibice byagurishijwe",
                    "supplier not set" to "uteganya ibicuruzwa ntiyashyizweho"
                )
                "French" -> mapOf(
                    "Tue" to "Mar",
                    "Wed" to "Mer",
                    "Thu" to "Jeu",
                    "Fri" to "Ven",
                    "Sat" to "Sam",
                    "Sun" to "Dim",
                    "Mon" to "Lun",

                    "Home" to "Accueil", "Inventory" to "Stock", "Reports" to "Rapports", "More" to "Plus",
                    "Go to top" to "Haut de page", "Go to bottom" to "Bas de page",
                    "IN STOCK" to "En stock", "AVAILABLE" to "Disponible", "LOW STOCK" to "Stock faible",
                    "Low stock" to "Stock faible", "OUT OF STOCK" to "Rupture de stock", "STOCKOUT" to "Rupture de stock",
                    "Out of stock" to "Rupture de stock", "INACTIVE" to "Inactif", "EXPIRED" to "Expiré",
                    "EXPIRED · HOLD" to "Périmé · À isoler", "EXPIRED · INACTIVE" to "Périmé · Inactif",
                    "Rice" to "Riz", "Sugar" to "Sucre", "Beans" to "Haricots", "Cooking Oil" to "Huile de cuisson", "Soap" to "Savon",
                    "pieces" to "Pièces", "boxes" to "Boîtes", "bottles" to "Bouteilles", "packs" to "Paquets",
                    "bags" to "Sacs", "cans" to "Boîtes", "jars" to "Bocaux", "litres" to "Litres",
                    "EXPIRING WITHIN 7 DAYS" to "EXPIRATION SOUS 7 JOURS",
                    "STOCK PREDICTIONS" to "PRÉVISIONS DE STOCK",
                    "DEMAND FORECAST" to "PRÉVISION DE LA DEMANDE",
                    "Expected demand · next 7 days" to "Demande prévue · 7 prochains jours",
                    "Forecast is calculated from recorded daily sales using linear regression. It is an estimate, not a guaranteed order quantity." to "La prévision utilise les ventes quotidiennes enregistrées avec la régression linéaire. C'est une estimation, pas une quantité de commande garantie.",
                    "PRODUCTS ANALYSED" to "PRODUITS ANALYSÉS",
                    "EXPIRING ≤ 30 DAYS" to "EXPIRATION ≤ 30 JOURS",
                    "Linear regression estimates demand for the next 7 days using each product's daily sales over the last 14 days. Record sales regularly to improve the estimate." to "La régression linéaire estime la demande des 7 prochains jours à partir des ventes quotidiennes des 14 derniers jours. Enregistrez régulièrement les ventes pour améliorer l'estimation.",
                    "No prediction data" to "Aucune donnée de prévision",
                    "Add active products and record sales to generate demand predictions." to "Ajoutez des produits actifs et enregistrez les ventes pour générer des prévisions.",
                    "14-day sales history and 7-day linear regression forecast" to "Historique des ventes sur 14 jours et prévision linéaire sur 7 jours",
                    "Recorded sales" to "Ventes enregistrées", "Predicted demand" to "Demande prévue",
                    "Current quantity" to "Quantité actuelle", "estimated 7-day demand" to "demande estimée sur 7 jours",
                    "URGENT: expired stock. Do not sell; remove it from sale and record a write-off." to "URGENT : stock périmé. Ne le vendez pas ; retirez-le de la vente et enregistrez une perte.",
                    "EXPIRY ADVICE: " to "CONSEIL D'EXPIRATION : ",
                    "days remaining. Prioritize this batch for sale before its expiry; do not sell after the expiry date." to "jours restants. Priorisez ce lot avant sa date d'expiration ; ne le vendez pas après cette date.",
                    "STOCKOUT ADVICE: check customer demand and supplier lead time before restocking." to "CONSEIL : rupture de stock. Vérifiez la demande client et le délai fournisseur avant le réapprovisionnement.",
                    "LOW-STOCK ADVICE: reorder soon if demand is continuing. Check the purchasing budget and supplier lead time." to "CONSEIL : stock faible. Commandez bientôt si la demande continue. Vérifiez le budget et le délai fournisseur.",
                    "DEMAND ADVICE: predicted demand is higher than current stock. Consider ordering about" to "CONSEIL : la demande prévue dépasse le stock actuel. Envisagez de commander environ",
                    "STOCK ADVICE: current quantity appears sufficient for the estimated demand. Review after new sales." to "CONSEIL : la quantité actuelle semble suffisante. Réévaluez après les prochaines ventes.",
                    "Limited sales history: this estimate is preliminary. Record more sales for a more useful trend." to "Historique de ventes limité : cette estimation est provisoire. Enregistrez plus de ventes pour améliorer la tendance.",
                    "PRIORITY ACTIONS" to "ACTIONS PRIORITAIRES",
                    "No low-stock or near-expiry products need attention right now." to "Aucun produit à stock faible ou proche de l'expiration ne nécessite d'attention maintenant.",
                    "low stock" to "stock faible", "Review demand and reorder if needed." to "Vérifiez la demande et recommandez si nécessaire.",
                    "days to expiry. Use FIFO and do not sell after expiry." to "jours avant expiration. Utilisez FIFO et ne vendez pas après expiration.",
                    "Planning support only: linear regression uses recorded sales, not external market data. Confirm orders with customers, suppliers and your budget." to "Outil d'aide à la planification : la régression linéaire utilise les ventes enregistrées, pas des données de marché externes. Confirmez les commandes selon la demande, les fournisseurs et le budget.",

                    "Shop overview" to "Vue d'ensemble", "Products and stock" to "Produits et stock",
                    "Business reports" to "Rapports commerciaux", "Business tools" to "Outils de gestion",
                    "PRODUCTS" to "PRODUITS", "IN STOCK" to "EN STOCK", "STOCKOUT" to "RUPTURE", "RESTOCK" to "RÉAPPRO.",
                    "Products" to "Produits", "Add product" to "Ajouter un produit", "All" to "Tous", "Available" to "Disponibles",
                    "Stockout" to "En rupture", "Restock" to "Réapprovisionner", "New stock" to "Nouveaux", "Expiring" to "Expiration", "Inactive" to "Inactifs",
                    "PROFIT & LOSS · TODAY" to "PROFITS ET PERTES · AUJOURD'HUI", "BUSINESS SETTINGS" to "PARAMÈTRES DE L'ENTREPRISE",
                    "APP LANGUAGE" to "LANGUE DE L'APPLICATION", "SAMPLE INVENTORY" to "STOCK DE DÉMONSTRATION",
                    "Add sample products" to "Ajouter des produits exemple", "Save this report as CSV" to "Enregistrer ce rapport en CSV",
                    "CURRENT BUSINESS VALUE" to "VALEUR ACTUELLE DE L'ENTREPRISE", "URGENT SHOP ALERTS" to "ALERTES URGENTES",
                    "TODAY'S SALES & CLOSING STOCK" to "VENTES DU JOUR ET STOCK DE CLÔTURE", "Record sale" to "Enregistrer la vente",
                    "Edit details" to "Modifier les détails", "Reactivate" to "Réactiver", "Deactivate" to "Désactiver",
                    "Starting capital" to "Capital de départ", "Update starting capital" to "Modifier le capital de départ", "Purchasing budget" to "Budget d'achat",
                    "Update purchasing budget" to "Modifier le budget d'achat", "ACTIVITY BOOK" to "JOURNAL D'ACTIVITÉ", "records" to "enregistrements",
                    "Save product" to "Enregistrer le produit", "Save changes" to "Enregistrer les modifications", "Cancel" to "Annuler",
                    "Product name" to "Nom du produit", "Supplier / seller" to "Fournisseur / vendeur",
                    "Quantity on hand" to "Quantité en stock", "Minimum stock" to "Stock minimum",
                    "Supplier unit cost (RWF)" to "Coût d'achat unitaire (RWF)", "Selling price (RWF)" to "Prix de vente (RWF)",
                    "Observed local market price / unit (RWF, optional)" to "Prix local observé par unité (RWF, facultatif)",
                    "Expected customer demand / next 14 days (optional)" to "Demande client prévue pour les 14 prochains jours (facultatif)",
                    "Expiry date YYYY-MM-DD" to "Date d'expiration AAAA-MM-JJ", "Stock unit" to "Unité de stock",
                    "Save sale" to "Enregistrer la vente", "Record stock-in" to "Enregistrer le réapprovisionnement",
                    "Stock in" to "Réapprovisionner", "Quantity received" to "Quantité reçue", "Quantity sold" to "Quantité vendue",
                    "Actual unit cost (RWF)" to "Coût unitaire réel (RWF)", "Actual selling price per unit (RWF)" to "Prix de vente réel par unité (RWF)",
                    "Cash" to "Trésorerie", "Inventory at cost" to "Stock au coût d'achat", "Edit" to "Modifier",
                    "Sales today" to "Ventes du jour", "Expired stock written off" to "Produits périmés sortis du stock",
                    "Profit / loss today" to "Bénéfice / perte du jour", "All-time profit / loss" to "Bénéfice / perte cumulés",
                    "Stock purchases today (cash flow)" to "Achats du jour (sortie de trésorerie)",
                    "Profit = sales − cost of sold goods − entered expenses." to "Bénéfice = ventes − coût d'achat des produits vendus − dépenses saisies.",
                    "Check these items before selling or placing a new order." to "Vérifiez ces produits avant la vente ou une nouvelle commande.",
                    "REMOVE EXPIRED STOCK" to "RETIRER LES PRODUITS PÉRIMÉS", "EXPIRING WITHIN 7 DAYS" to "EXPIRATION SOUS 7 JOURS",
                    "RESTOCK WATCH" to "SURVEILLANCE DU RÉAPPROVISIONNEMENT", "EXPIRY WATCH" to "SURVEILLANCE DES DATES",
                    "All products are above minimum stock." to "Tous les produits dépassent le stock minimum.", "Nothing expires within 30 days." to "Aucun produit n'expire dans les 30 jours.",
                    "EXPIRED STOCK · write off to remove from inventory" to "STOCK PÉRIMÉ · sortir du stock pour le retirer", "Write off" to "Sortir du stock",
                    "loss" to "perte", "Sales, stock received and business expenses, newest first" to "Ventes, entrées de stock et dépenses, des plus récentes aux plus anciennes",
                    "No activity yet. Use Record sale, Stock in, or Record operating expense to start the book." to "Aucune activité. Enregistrez une vente, une entrée de stock ou une dépense pour commencer le journal.",
                    "Closing stock now" to "Stock restant maintenant", "at cost" to "au coût d'achat",
                    "Add products to see the closing stock list." to "Ajoutez des produits pour afficher le stock restant.",
                    "Operating expense" to "Dépense d'exploitation", "Amount paid (RWF)" to "Montant payé (RWF)",
                    "Choose a business cost" to "Choisissez une charge",
                    "English" to "Anglais", "Kinyarwanda" to "Kinyarwanda",
                    "Manpower" to "Personnel", "Electricity" to "Électricité", "Security" to "Sécurité", "Rent" to "Loyer",
                    "Transport" to "Transport", "Maintenance" to "Entretien", "Communication" to "Communication", "Other" to "Autre",
                    "Details (optional)" to "Détails (facultatif)", "Describe expense" to "Décrire la dépense", "Save expense" to "Enregistrer la dépense",
                    "French" to "Français", "Edit product" to "Modifier le produit", "INACTIVE" to "INACTIF", "EXPIRED · HOLD" to "EXPIRÉ · BLOQUÉ",
                    "BUSINESS REPORTS" to "RAPPORTS COMMERCIAUX",
                    "OUT OF STOCK" to "RUPTURE DE STOCK", "LOW STOCK" to "STOCK FAIBLE", "AVAILABLE" to "DISPONIBLE", "Supplier" to "Fournisseur",
                    "Low stock" to "Stock faible", "Out of stock" to "En rupture", "Expired" to "Périmé",
                    "LIVE PRODUCT MIX" to "ÉTAT DES PRODUITS", "Share of active product types by stock status" to "Répartition des produits actifs par niveau de stock",
                    "Add active products to see this chart." to "Ajoutez des produits actifs pour afficher ce graphique.",
                    "SHOP GUIDANCE" to "CONSEILS DE GESTION", "Based on recorded stock movement from the last 14 days and current active stock." to "Basé sur les mouvements de stock des 14 derniers jours et le stock actif actuel.",
                    "CUSTOMER DEMAND & MARKET OUTLOOK" to "DEMANDE CLIENT ET PERSPECTIVES DU MARCHÉ",
                    "A 14-day estimate based on recorded sales over the last 30 days, or the demand you enter for a product. Market prices are entered manually; no live price feed is connected." to "Estimation sur 14 jours basée sur les ventes des 30 derniers jours ou la demande saisie. Les prix du marché sont saisis manuellement ; aucune source de prix en direct n'est connectée.",
                    "Record product sales or enter expected customer demand in product details to create an outlook." to "Enregistrez les ventes ou saisissez la demande prévue dans les détails du produit pour obtenir une estimation.",
                    "Estimated demand next 14 days" to "Demande estimée pour les 14 prochains jours", "available" to "disponible", "suggested restock" to "réapprovisionnement suggéré",
                    "Customer signal" to "Signal client", "manager-entered expected demand" to "Demande prévue saisie par le responsable", "sales history: " to "Historique des ventes : ",
                    "Action: demand may exceed current stock. Check supplier lead time and budget before ordering." to "Action : la demande peut dépasser le stock. Vérifiez les délais fournisseur et le budget avant de commander.",
                    "Action: no recent sales were recorded. Ask customers before increasing this order." to "Action : aucune vente récente n'est enregistrée. Demandez aux clients avant d'augmenter la commande.",
                    "Action: stock appears sufficient for this estimate. Review again after recording sales." to "Action : le stock semble suffisant pour cette estimation. Réévaluez après avoir enregistré les ventes.",
                    "Warning: selling price is below the recorded unit cost; each sale may lose money." to "Attention : le prix de vente est inférieur au coût unitaire enregistré ; chaque vente peut entraîner une perte.",
                    "Gross margin per unit" to "Marge brute par unité", "Shop name" to "Nom du magasin", "This name appears in the fixed app header." to "Ce nom apparaît dans l'en-tête fixe de l'application.",
                    "Default minimum stock for new products" to "Stock minimum par défaut des nouveaux produits", "Each product can still use its own minimum in Edit details." to "Chaque produit peut garder son propre minimum dans Modifier les détails.",
                    "CURRENT STOCKOUT" to "RUPTURES DE STOCK ACTUELLES", "No active products are currently at zero. Previous stockout events remain in the activity record below." to "Aucun produit actif n'est actuellement à zéro. Les ruptures précédentes restent dans l'historique ci-dessous.",
                    "Suggested order" to "Commande suggérée", "RECENT STOCKOUT EVENTS" to "RUPTURES RÉCENTES", "No stockout events are recorded yet. Record a sale that reaches zero to create one." to "Aucune rupture enregistrée. Saisissez une vente qui met le stock à zéro pour en créer une.", "still at zero" to "toujours à zéro", "restocked since" to "réapprovisionné depuis",
                    "Your price is above observed market price by" to "Votre prix dépasse le prix observé du marché de", "Your price is below observed market price by" to "Votre prix est inférieur au prix observé du marché de",
                    "Your price matches the observed market price." to "Votre prix correspond au prix observé du marché.", "Observed market" to "Marché observé",
                    "Add an observed local market price in product details to compare pricing." to "Ajoutez le prix local observé dans les détails du produit pour comparer les prix.",
                    "Planning estimate only. Confirm demand and local prices with customers and suppliers before purchasing." to "Estimation indicative uniquement. Vérifiez la demande et les prix locaux auprès des clients et fournisseurs avant tout achat.",
                    "These are transparent business rules, not a trained machine-learning forecast. More complete sales records make the guidance more useful." to "Ces conseils suivent des règles commerciales explicites et ne proviennent pas d'un modèle prédictif entraîné. Des ventes mieux renseignées améliorent les conseils.",
                    "No sales were recorded in the last 14 days. Record sales daily so reorder guidance can identify fast-moving products." to "Aucune vente n'a été enregistrée ces 14 derniers jours. Saisissez les ventes chaque jour pour repérer les produits qui partent vite.",
                    "Remove expired goods from sale and use Inventory → Write off to record the loss and correct stock counts." to "Retirez les produits périmés de la vente et utilisez Stock → Sortir du stock pour enregistrer la perte et corriger les quantités.",
                    "Prioritize first-expiring items for sale using FIFO. Consider a safe, clearly marked markdown before expiry if your product rules allow it." to "Vendez d'abord les produits dont la date expire le plus tôt (FIFO). Si les règles du produit le permettent, affichez clairement une réduction avant expiration.",
                    "Stock movement looks balanced in this period. Keep recording sales, purchases, and expenses to track the trend." to "Les mouvements semblent équilibrés sur cette période. Continuez à enregistrer les ventes, achats et dépenses.",
                    "Not set" to "Non renseigné", "Supplier cost" to "Coût d'achat", "Selling price" to "Prix de vente",
                    "Observed market price RWF" to "Prix observé du marché RWF", "Expected demand next 14 days" to "Demande prévue dans 14 jours",
                    "Expected gross margin per unit" to "Marge brute prévue par unité", "On hand" to "En stock", "Minimum" to "Minimum",
                    "Sold" to "Vendu", "sales" to "ventes", "gross profit" to "bénéfice brut",
                    "Remaining stock at cost" to "Valeur du stock restant au coût d'achat", "Suggested order" to "Commande suggérée",
                    "Restock stockout" to "Réapprovisionner la rupture", "Hold expired item" to "Produit expiré",
                    "Previous" to "Précédent", "Next" to "Suivant",
                    "Recorded sales" to "Ventes enregistrées", "Cost of goods sold" to "Coût des marchandises vendues", "Gross profit" to "Bénéfice brut",
                    "Operating expenses" to "Charges d'exploitation", "Expired / damaged stock loss" to "Perte des produits périmés ou endommagés",
                    "Net profit / loss" to "Bénéfice / perte nette", "Purchases (cash out)" to "Achats (sortie d'argent)",
                    "Net cash movement" to "Mouvement net de trésorerie", "STOCK MOVEMENT BY UNIT" to "MOUVEMENT DU STOCK PAR UNITÉ",
                    "Received" to "Reçus", "Written off" to "Sortis du stock",
                    "SALE" to "VENTE", "STOCK IN" to "ENTRÉE DE STOCK", "WRITTEN OFF" to "PASSÉS EN PERTE",
                    "STOCK CORRECTION" to "CORRECTION DE STOCK", "PRODUCT UPDATED" to "PRODUIT MODIFIÉ",
                    "PRODUCT DEACTIVATED" to "PRODUIT DÉSACTIVÉ", "PRODUCT REACTIVATED" to "PRODUIT RÉACTIVÉ",
                    "sold" to "vendus", "received" to "reçus", "cost" to "coût", "Quantity reached zero for" to "La quantité est tombée à zéro pour",
                    "Use Restock stockout to record received stock." to "Utilisez Réapprovisionner la rupture pour enregistrer les articles reçus.",
                    "expired/damaged · loss" to "périmés/endommagés · perte", "Inventory count corrected by" to "Stock corrigé de",
                    "Product details saved; previous unit cost was" to "Détails du produit enregistrés ; ancien coût unitaire :",
                    "Hidden from active inventory; record retained" to "Masqué, historique conservé", "Returned to active inventory" to "Remis dans le stock actif",
                    "Recorded sales today · live stock balance as of now" to "Ventes enregistrées aujourd'hui · stock disponible maintenant",
                    "No sales recorded today yet. Sales entered with Record sale will appear here." to "Aucune vente enregistrée aujourd'hui. Les ventes saisies apparaîtront ici.",
                    "Sold today" to "Vendus aujourd'hui", "For a trustworthy close, count physical stock and record any difference in Edit details. This snapshot is based on entries made in the app." to "Pour une clôture fiable, comptez le stock physique et saisissez tout écart dans Modifier les détails. Cet aperçu dépend des données de l'application.",
                    "Record operating expense" to "Enregistrer une dépense", "Choose a day, month or year. Export saves a CSV file you can open in a spreadsheet." to "Choisissez un jour, un mois ou une année. Le rapport CSV peut être ouvert dans un tableur.",
                    "Practice data changes inventory valuation but does not add sales or purchase transactions. Use for testing." to "Les données de test modifient la valeur du stock mais n'ajoutent aucune vente ni aucun achat. À utiliser pour tester.",
                    "Sample products already exist." to "Les produits exemple existent déjà.", "sample products added." to "produits exemple ajoutés.",
                    "SMARTSTOCK RWANDA - BUSINESS REPORT" to "SMARTSTOCK RWANDA - RAPPORT COMMERCIAL", "Period" to "Période", "Generated" to "Généré",
                    "Records included" to "Enregistrements inclus", "FINANCIAL SUMMARY" to "RÉSUMÉ FINANCIER", "Sales revenue (RWF)" to "Chiffre d'affaires (RWF)",
                    "Cost of goods sold (RWF)" to "Coût des marchandises vendues (RWF)", "Gross profit (RWF)" to "Bénéfice brut (RWF)",
                    "Operating expenses (RWF)" to "Charges d'exploitation (RWF)", "Expense" to "Dépense", "Expired/damaged stock write-off loss (RWF)" to "Perte sur stock périmé ou endommagé (RWF)",
                    "Net profit or loss (RWF)" to "Bénéfice ou perte nette (RWF)", "Purchases paid (RWF)" to "Achats payés (RWF)",
                    "Net cash movement (RWF)" to "Mouvement net de trésorerie (RWF)", "Item counts received (mixed units)" to "Quantités reçues (unités mélangées)",
                    "Item counts sold (mixed units)" to "Quantités vendues (unités mélangées)", "Item counts written off (mixed units)" to "Quantités sorties (unités mélangées)",
                    "QUANTITY MOVEMENT BY UNIT" to "MOUVEMENT DES QUANTITÉS PAR UNITÉ", "Unit" to "Unité", "Starting capital (RWF)" to "Capital de départ (RWF)",
                    "Current business value today (RWF)" to "Valeur actuelle de l'entreprise (RWF)", "Change from starting capital today (RWF)" to "Écart par rapport au capital de départ (RWF)",
                    "MONTHLY BREAKDOWN" to "DÉTAIL MENSUEL", "DAILY BREAKDOWN" to "DÉTAIL QUOTIDIEN", "Sales RWF" to "Ventes RWF",
                    "Write-off loss RWF" to "Pertes enregistrées RWF", "ACTIVITY LEDGER" to "JOURNAL DES ACTIVITÉS", "Date and time" to "Date et heure",
                    "Type" to "Type", "Product or note" to "Produit ou note", "Quantity" to "Quantité", "Amount RWF" to "Montant RWF",
                    "Cost of goods RWF" to "Coût des marchandises RWF", "Sale" to "Vente", "Stock-in purchase" to "Achat entré en stock",
                    "Expired/damaged stock write-off" to "Sortie du stock périmé ou endommagé", "Product reached zero stock" to "Produit en rupture de stock",
                    "Stock count correction" to "Correction du stock", "Product details edited" to "Détails du produit modifiés",
                    "Product deactivated" to "Produit désactivé", "Product reactivated" to "Produit réactivé",
                    "CURRENT STOCK SNAPSHOT (generated today; not historical)" to "ÉTAT DU STOCK (aujourd'hui ; pas historique)",
                    "Product" to "Produit", "Supplier cost RWF" to "Coût fournisseur RWF", "Selling price RWF" to "Prix de vente RWF",
                    "Expiry" to "Expiration", "Stock value RWF" to "Valeur du stock RWF", "Status" to "État",
                    "SHOP GUIDANCE - LAST 14 DAYS" to "CONSEILS DE GESTION - 14 DERNIERS JOURS", "Advice" to "Conseil", "NOTE" to "NOTE",
                    "This report includes only records entered in SmartStock. Profit is sales less cost of sold goods, operating expenses, and write-offs." to "Ce rapport comprend uniquement les données saisies dans SmartStock. Le bénéfice correspond aux ventes moins le coût des produits, les charges et les pertes de stock.",
                    "No stock movement recorded in this period." to "Aucun mouvement de stock enregistré sur cette période.", "ACTIVITY IN THIS PERIOD" to "ACTIVITÉ SUR CETTE PÉRIODE",
                    "No sales, purchases or expenses recorded for this period." to "Aucune vente, aucun achat ni dépense enregistré sur cette période.",
                    "LIVE STOCK SNAPSHOT · today" to "ÉTAT DU STOCK · aujourd'hui",
                    "Report records:" to "Enregistrements du rapport :", "Quantities are grouped by unit. Based on entries recorded in this app." to "Les quantités sont regroupées par unité. Données saisies dans cette application.",
                    "Stock movement today" to "Mouvement du stock aujourd'hui", "none recorded" to "aucun enregistré", "Sales" to "Ventes", "P/L" to "Bénéfice/Perte",
                    "Last stock-in" to "Dernier réapprovisionnement", "Archived from active sales; stock history is preserved." to "Retiré des ventes actives ; historique du stock conservé.",
                    "All products require an expiry date in YYYY-MM-DD format." to "Chaque produit doit avoir une date d'expiration au format AAAA-MM-JJ.",
                    "A product with this name already exists. Edit that product instead." to "Un produit portant ce nom existe déjà. Modifiez-le plutôt.",
                    "Enter a valid expiry date as YYYY-MM-DD." to "Saisissez une date d'expiration valide au format AAAA-MM-JJ.",
                    "Please complete the required fields and use a unique product name." to "Remplissez les champs requis et choisissez un nom de produit unique.",
                    "Changing quantity records a stock-count correction in the activity book." to "La modification de la quantité sera inscrite comme correction dans le journal.",
                    "Total purchase" to "Total de l'achat", "Sale total" to "Total de la vente", "estimated gross profit" to "bénéfice brut estimé",
                    "Recording the full available quantity will show this item as STOCKOUT." to "La vente de toute la quantité disponible indiquera une RUPTURE DE STOCK.",
                    "Write off expired stock" to "Sortir le stock périmé", "expired date" to "date d'expiration",
                    "Units to remove" to "Quantité à retirer", "Recorded inventory loss" to "Perte de stock enregistrée",
                    "This lowers stock and profit. It does not reduce cash again because the purchase was already paid." to "Cela réduit le stock et le bénéfice. La trésorerie n'est pas réduite une seconde fois car l'achat a déjà été payé.",
                    "Confirm write-off" to "Confirmer la sortie", "Amount (RWF)" to "Montant (RWF)", "Save" to "Enregistrer", "Paid" to "Payé",
                    "This is today’s stock/capital snapshot, not a historical position for the selected report period." to "Cet aperçu du stock et du capital est actuel, pas historique pour la période sélectionnée.",
                    "Choose a folder and tap Save to finish exporting the CSV report." to "Choisissez un dossier puis appuyez sur Enregistrer pour terminer l'export CSV.",
                    "Current business value" to "Valeur actuelle de l'entreprise", "Deactivate product?" to "Désactiver ce produit ?", "Reactivate product?" to "Réactiver ce produit ?",
                    "This hides" to "Cela masque", "from active inventory and prevents quick sales. Its product data, quantity, and history stay saved. Find it under" to "du stock actif et empêche les ventes rapides. Ses données, quantités et historique sont conservés. Retrouvez-le dans",
                    "to reactivate it." to "pour le réactiver.", "This returns" to "Cela remet", "to active inventory. Its saved quantity and history will be kept." to "dans le stock actif. Sa quantité et son historique seront conservés.",
                    "7-day demand" to "demande sur 7 jours",
                    "Actions" to "Actions",
                    "Available products" to "Produits disponibles",
                    "Available units" to "Quantités disponibles",
                    "Buying price" to "Prix d'achat",
                    "DAILY INCOME · PROFIT & LOSS" to "REVENU DU JOUR · BÉNÉFICE ET PERTE",
                    "EXPIRED ITEMS" to "PRODUITS PÉRIMÉS",
                    "Enter product name" to "Saisir le nom du produit",
                    "Expires" to "Expire",
                    "Expiry date" to "Date d'expiration",
                    "Hide" to "Masquer",
                    "INVENTORY TRANSACTION HISTORY" to "HISTORIQUE DES TRANSACTIONS DE STOCK",
                    "Linear regression" to "Régression linéaire",
                    "NEXT" to "SUIVANT",
                    "OVERVIEW" to "APERÇU",
                    "PREDICTION RECOMMENDATIONS" to "RECOMMANDATIONS DES PRÉVISIONS",
                    "PRODUCT STOCK SUMMARY" to "RÉSUMÉ DU STOCK DES PRODUITS",
                    "Product status" to "État du produit",
                    "Restore" to "Restaurer",
                    "STOCK MOVEMENT" to "MOUVEMENT DU STOCK",
                    "STOCK OUT" to "SORTIE DE STOCK",
                    "STOCK VALUE · COST" to "VALEUR DU STOCK · COÛT",
                    "Sales income today" to "Revenu des ventes aujourd'hui",
                    "Search products in stock" to "Rechercher les produits en stock",
                    "See all" to "Voir tout",
                    "Sell" to "Vendre",
                    "Stock in / Add product" to "Entrée de stock / Ajouter un produit",
                    "Stock out / Sell" to "Sortie de stock / Vendre",
                    "TOTAL PRODUCTS" to "TOTAL DES PRODUITS",
                    "All products require an expiry date in YYYY-MM-DD format." to "Chaque produit doit avoir une date d'expiration au format AAAA-MM-JJ.",
                    "Expiry date YYYY-MM-DD" to "Date d'expiration AAAA-MM-JJ",
                    "Enter a valid expiry date as YYYY-MM-DD." to "Saisissez une date d'expiration valide au format AAAA-MM-JJ.",
                    "STOCK VALUE AT COST" to "Valeur du stock au coût d'achat",
                    "Current quantity multiplied by buying cost" to "Quantité actuelle multipliée par le coût d'achat",
                    "EXPIRED PRODUCTS AND ESTIMATED LOSS" to "PRODUITS PÉRIMÉS ET PERTE ESTIMÉE",
                    "Estimated expired-stock loss. Write off the product in Inventory to record it in profit and loss." to "Perte estimée. Passez le produit en perte dans le stock pour l'enregistrer dans le compte de résultat.",
                    "Write-off loss by product" to "Perte enregistrée par produit",
                    "Go to top" to "Aller en haut",
                    "Go to bottom" to "Aller en bas",
                    "This week" to "Cette semaine",
                    "Today" to "Aujourd'hui",
                    "Welcome to your smart shop manager" to "Bienvenue dans votre gestionnaire de magasin",
                    "days" to "jours",
                    "products" to "produits",
                    "units received" to "unités reçues",
                    "units sold" to "unités vendues",
                    "supplier not set" to "fournisseur non renseigné"
                )
                else -> emptyMap()
            }
        }
    }
    return dictionary[text] ?: text
}

private fun displayUnit(unit: String, language: String): String {
    val key = when (unit.trim().lowercase(Locale.ROOT)) {
        "piece", "pieces" -> "pieces"
        "box", "boxes" -> "boxes"
        "bottle", "bottles" -> "bottles"
        "pack", "packs" -> "packs"
        "bag", "bags" -> "bags"
        "can", "cans" -> "cans"
        "jar", "jars" -> "jars"
        "kg", "kilogram", "kilograms" -> "kg"
        "litre", "litres", "liter", "liters" -> "litres"
        else -> return unit
    }
    return when (language) {
        "Kinyarwanda" -> when (key) {
            "pieces" -> "Ibice"; "boxes" -> "Amakarito"; "bottles" -> "Amacupa"
            "packs" -> "Amapaki"; "bags" -> "Imifuka"; "cans" -> "Amabati"
            "jars" -> "Ibibindi"; "kg" -> "kg"; else -> "Litiro"
        }
        "French" -> when (key) {
            "pieces" -> "Pièces"; "boxes" -> "Boîtes"; "bottles" -> "Bouteilles"
            "packs" -> "Paquets"; "bags" -> "Sacs"; "cans" -> "Boîtes"
            "jars" -> "Bocaux"; "kg" -> "kg"; else -> "Litres"
        }
        else -> when (key) {
            "pieces" -> "pieces"; "boxes" -> "boxes"; "bottles" -> "bottles"
            "packs" -> "packs"; "bags" -> "bags"; "cans" -> "cans"
            "jars" -> "jars"; "kg" -> "kg"; else -> "litres"
        }
    }
}

private fun addSampleInventory(
    products: MutableList<StockProduct>,
    transactions: MutableList<StockTransaction>
): Int {
    val sampleExpiry = futureSampleExpiry()
    val samples = listOf(
        StockProduct(name = "Rice", quantity = 50, minimum = 10, unitCost = 1200, sellingPrice = 1500, supplier = "Local Supplier", unit = "kg", expiry = sampleExpiry),
        StockProduct(name = "Sugar", quantity = 30, minimum = 8, unitCost = 1100, sellingPrice = 1400, supplier = "Local Supplier", unit = "kg", expiry = sampleExpiry),
        StockProduct(name = "Cooking Oil", quantity = 20, minimum = 5, unitCost = 2500, sellingPrice = 3000, supplier = "Wholesale Supplier", unit = "bottles", expiry = sampleExpiry),
        StockProduct(name = "Soap", quantity = 40, minimum = 10, unitCost = 700, sellingPrice = 1000, supplier = "Wholesale Supplier", unit = "pieces", expiry = sampleExpiry),
        StockProduct(name = "Beans", quantity = 25, minimum = 8, unitCost = 900, sellingPrice = 1200, supplier = "Local Supplier", unit = "kg", expiry = sampleExpiry)
    )
    var added = 0
    samples.forEach { sample ->
        val existingIndex = products.indexOfFirst { it.name.equals(sample.name, ignoreCase = true) }
        if (existingIndex < 0) {
            products.add(sample)
            added++
        } else if (products[existingIndex].expiry.isBlank()) {
            products[existingIndex] = products[existingIndex].copy(expiry = sampleExpiry, updatedAt = System.currentTimeMillis())
        }
    }
    return added
}

private fun futureSampleExpiry(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(
    Calendar.getInstance().apply { add(Calendar.YEAR, 1) }.time
)

private fun parseDate(s: String): Date? {
    val value = s.trim()
    if (!value.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) return null
    return try {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val position = java.text.ParsePosition(0)
        val parsed = formatter.parse(value, position)
        if (parsed != null && position.index == value.length && formatter.format(parsed) == value) parsed else null
    } catch (_: Exception) { null }
}

private fun expiryDays(s: String): Int? {
    val expiryDate = parseDate(s) ?: return null
    return try {
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("Africa/Kigali")
        }.format(Date())
        val todayDate = parseDate(todayIso) ?: return null
        ((expiryDate.time - todayDate.time) / 86400000L).toInt()
    } catch (_: Exception) { null }
}

private fun readProducts(s: String): List<StockProduct> = try {
    val array = JSONArray(s)
    (0 until array.length()).map { index ->
        val item = array.getJSONObject(index)
        StockProduct(
            name = item.getString("name"),
            quantity = item.getInt("quantity"),
            minimum = item.getInt("minimum"),
            unitCost = item.getLong("unitCost"),
            sellingPrice = item.optLong("sellingPrice", item.optLong("unitCost", 0)),
            supplier = item.optString("supplier", ""),
            expiry = item.optString("expiry", ""),
            stockedAt = item.optLong("stockedAt", 0),
            id = item.optString("id", UUID.randomUUID().toString()),
            active = item.optBoolean("active", true),
            unit = item.optString("unit", "pieces"),
            marketPrice = item.optLong("marketPrice", 0),
            demand14 = item.optInt("demand14", 0),
            updatedAt = item.optLong("updatedAt", 0)
        )
    }
} catch (_: Exception) { emptyList() }

private fun writeProducts(products: List<StockProduct>): String = JSONArray().apply {
    products.forEach { product ->
        put(JSONObject().apply {
            put("name", product.name); put("quantity", product.quantity); put("minimum", product.minimum)
            put("unitCost", product.unitCost); put("sellingPrice", product.sellingPrice)
            put("supplier", product.supplier); put("expiry", product.expiry); put("stockedAt", product.stockedAt)
            put("id", product.id); put("active", product.active); put("unit", product.unit)
            put("marketPrice", product.marketPrice); put("demand14", product.demand14); put("updatedAt", product.updatedAt)
        })
    }
}.toString()

private fun readTx(s: String): List<StockTransaction> = try {
    val array = JSONArray(s)
    (0 until array.length()).map { index ->
        val item = array.getJSONObject(index)
        StockTransaction(
            kind = item.getString("kind"), name = item.optString("name", ""),
            qty = item.optInt("qty", 0), amount = item.optLong("amount", 0),
            cost = item.optLong("cost", 0), time = item.optLong("time", 0),
            productId = item.optString("productId", ""), unit = item.optString("unit", "units"),
            id = item.optString("id", UUID.randomUUID().toString())
        )
    }
} catch (_: Exception) { emptyList() }

private fun writeTx(transactions: List<StockTransaction>): String = JSONArray().apply {
    transactions.forEach { transaction ->
        put(JSONObject().apply {
            put("kind", transaction.kind); put("name", transaction.name); put("qty", transaction.qty)
            put("amount", transaction.amount); put("cost", transaction.cost); put("time", transaction.time)
            put("productId", transaction.productId); put("unit", transaction.unit)
            put("id", transaction.id)
        })
    }
}.toString()
