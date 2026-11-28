
package dev.sketchide.pro

import android.os.Bundle
import android.util.Log
import android.util.Patterns
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import dev.sketchide.pro.databinding.ActivityGuestSignupBinding
import dev.sketchide.pro.databinding.ActivityLoginBinding
import dev.sketchide.pro.databinding.ActivityMainBinding
import dev.sketchide.pro.databinding.ActivityProfileSetupBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore
    private lateinit var credentialManager: CredentialManager

    private var loginBinding: ActivityLoginBinding? = null
    private var profileBinding: ActivityProfileSetupBinding? = null
    private var guestBinding: ActivityGuestSignupBinding? = null
    private var mainBinding: ActivityMainBinding? = null

    private var signaturePad: SignaturePadView? = null

    companion object {
        private const val TAG = "SKETCHIDE_AUTH"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()
        credentialManager = CredentialManager.create(this)

        if (auth.currentUser == null) {
            showLogin()
        } else {
            checkUserProfile()
        }
    }

    // LOGIN SCREEN

    private fun showLogin() {
        val binding = ActivityLoginBinding.inflate(layoutInflater)

        loginBinding = binding
        profileBinding = null
        guestBinding = null
        mainBinding = null
        signaturePad = null

        setContentView(binding.root)

        binding.tvLoginMessage.visibility = View.GONE

        binding.btnGoogleSignIn.setOnClickListener {
            startGoogleSignIn()
        }

        binding.btnGuestSignUp.setOnClickListener {
            showGuestSignup()
        }
    }

    // GOOGLE SIGN IN

    private fun startGoogleSignIn() {
        val binding = loginBinding ?: return

        binding.btnGoogleSignIn.isEnabled = false
        binding.tvLoginMessage.visibility = View.GONE

        lifecycleScope.launch {
            try {
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(
                        getString(R.string.default_web_client_id)
                    )
                    .build()

                val googleRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val result = try {
                    credentialManager.getCredential(
                        context = this@MainActivity,
                        request = googleRequest
                    )
                } catch (e: NoCredentialException) {

                    Log.w(
                        TAG,
                        "No Google ID credential found. Trying button flow."
                    )

                    val buttonOption =
                        GetSignInWithGoogleOption.Builder(
                            getString(R.string.default_web_client_id)
                        ).build()

                    val buttonRequest =
                        GetCredentialRequest.Builder()
                            .addCredentialOption(buttonOption)
                            .build()

                    credentialManager.getCredential(
                        context = this@MainActivity,
                        request = buttonRequest
                    )
                }

                val credential = result.credential

                if (
                    credential is CustomCredential &&
                    credential.type ==
                    GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleCredential =
                        GoogleIdTokenCredential.createFrom(
                            credential.data
                        )

                    Log.d(TAG, "Google ID Token received")

                    firebaseLogin(googleCredential.idToken)

                } else {
                    throw IllegalStateException(
                        "Unexpected credential type: ${credential.type}"
                    )
                }

            } catch (e: GetCredentialException) {

                Log.e(TAG, "Google Credential error", e)

                showLoginError(
                    "Google sign-in failed.\n${e.type}"
                )

            } catch (e: Exception) {

                Log.e(TAG, "Google Sign In error", e)

                showLoginError(
                    "Error: ${e.localizedMessage ?: e.javaClass.simpleName}"
                )
            }
        }
    }

    private fun showLoginError(message: String) {
        loginBinding?.let {
            it.btnGoogleSignIn.isEnabled = true
            it.tvLoginMessage.text = message
            it.tvLoginMessage.visibility = View.VISIBLE
        }
    }

    // FIREBASE GOOGLE AUTHENTICATION

    private fun firebaseLogin(idToken: String) {
        val firebaseCredential =
            GoogleAuthProvider.getCredential(idToken, null)

        auth.signInWithCredential(firebaseCredential)
            .addOnCompleteListener(this) { task ->

                if (task.isSuccessful) {
                    Log.d(TAG, "Firebase authentication successful")
                    checkUserProfile()

                } else {
                    Log.e(
                        TAG,
                        "Firebase authentication failed",
                        task.exception
                    )

                    showLoginError(
                        "Firebase error:\n${
                            task.exception?.localizedMessage
                                ?: "Sign-in failed."
                        }"
                    )
                }
            }
    }

    // CHECK USER PROFILE

    private fun checkUserProfile() {
        val user = auth.currentUser

        if (user == null) {
            showLogin()
            return
        }

        db.collection("users")
            .document(user.uid)
            .get()
            .addOnSuccessListener { document ->

                val displayName =
                    document.getString("displayName")

                if (
                    document.exists() &&
                    !displayName.isNullOrBlank()
                ) {
                    Log.d(TAG, "Existing user profile found")
                    showHome()

                } else if (user.isAnonymous) {
                    Log.d(TAG, "Incomplete anonymous account")

                    auth.signOut()
                    showLogin()

                } else {
                    Log.d(TAG, "New Google profile required")
                    showProfileSetup()
                }
            }
            .addOnFailureListener { exception ->

                Log.e(TAG, "Profile loading failed", exception)

                showLogin()

                loginBinding?.let {
                    it.tvLoginMessage.text =
                        "Unable to load profile: ${
                            exception.localizedMessage
                        }"

                    it.tvLoginMessage.visibility = View.VISIBLE
                }
            }
    }

    // GUEST SIGNUP SCREEN

    private fun showGuestSignup() {
        val binding =
            ActivityGuestSignupBinding.inflate(layoutInflater)

        guestBinding = binding
        loginBinding = null
        profileBinding = null
        mainBinding = null

        setContentView(binding.root)

        binding.tvGuestError.visibility = View.GONE

        val pad = SignaturePadView(this)
        signaturePad = pad

        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )

        binding.signatureContainer.addView(
            pad,
            0,
            params
        )

        pad.onSignatureChanged = {
            binding.tvSignatureHint.visibility =
                if (pad.hasSignature) View.GONE else View.VISIBLE
        }

        binding.btnClearSignature.setOnClickListener {
            pad.clearSignature()
        }

        binding.tvPrivacyPolicy.setOnClickListener {
            showPrivacyPolicy()
        }

        binding.tvTermsOfService.setOnClickListener {
            showTermsOfService()
        }

        binding.btnGuestContinue.setOnClickListener {
            registerGuest()
        }
    }

    // GUEST VALIDATION

    private fun registerGuest() {
        val binding = guestBinding ?: return
        val pad = signaturePad ?: return

        val displayName =
            binding.etGuestName.text.toString().trim()

        val email =
            binding.etGuestEmail.text.toString().trim()

        if (displayName.isBlank()) {
            showGuestError("Please enter your display name.")
            return
        }

        if (displayName.length > 30) {
            showGuestError(
                "Your display name must not exceed 30 characters."
            )
            return
        }

        if (email.isBlank()) {
            showGuestError("Please enter your email address.")
            return
        }

        if (
            email.length > 254 ||
            !Patterns.EMAIL_ADDRESS.matcher(email).matches()
        ) {
            showGuestError("Please enter a valid email address.")
            return
        }

        if (!binding.cbGuestPrivacy.isChecked) {
            showGuestError(
                "Please agree to the Privacy Policy."
            )
            return
        }

        if (!binding.cbGuestTerms.isChecked) {
            showGuestError(
                "Please agree to the Terms of Service."
            )
            return
        }

        if (!pad.hasSignature) {
            showGuestError(
                "Please draw your signature before continuing."
            )
            return
        }

        binding.btnGuestContinue.isEnabled = false
        binding.tvGuestError.visibility = View.GONE

        val currentUser = auth.currentUser

        if (currentUser != null && currentUser.isAnonymous) {

            saveGuestProfile(
                currentUser.uid,
                displayName,
                email
            )

        } else if (currentUser == null) {

            auth.signInAnonymously()
                .addOnCompleteListener(this) { task ->

                    if (task.isSuccessful) {
                        val user = auth.currentUser

                        if (user != null) {
                            saveGuestProfile(
                                user.uid,
                                displayName,
                                email
                            )
                        } else {
                            guestRegistrationError(
                                "Unable to create guest account."
                            )
                        }

                    } else {
                        Log.e(
                            TAG,
                            "Anonymous authentication failed",
                            task.exception
                        )

                        guestRegistrationError(
                            task.exception?.localizedMessage
                                ?: "Guest registration failed."
                        )
                    }
                }

        } else {
            guestRegistrationError(
                "Another account is already active."
            )
        }
    }

    // SAVE GUEST PROFILE

    private fun saveGuestProfile(
        uid: String,
        displayName: String,
        email: String
    ) {
        val profile = hashMapOf<String, Any>(
            "displayName" to displayName,
            "email" to email,
            "accountType" to "guest",
            "privacyAccepted" to true,
            "termsAccepted" to true,
            "acceptedAt" to FieldValue.serverTimestamp(),
            "createdAt" to FieldValue.serverTimestamp()
        )

        db.collection("users")
            .document(uid)
            .set(profile)
            .addOnSuccessListener {

                Log.d(TAG, "Guest profile saved successfully")
                showHome()
            }
            .addOnFailureListener { exception ->

                Log.e(TAG, "Guest profile save failed", exception)

                guestRegistrationError(
                    exception.localizedMessage
                        ?: "Unable to save guest profile."
                )
            }
    }

    private fun showGuestError(message: String) {
        guestBinding?.let {
            it.tvGuestError.text = message
            it.tvGuestError.visibility = View.VISIBLE
        }
    }

    private fun guestRegistrationError(message: String) {
        guestBinding?.let {
            it.btnGuestContinue.isEnabled = true
            it.tvGuestError.text = message
            it.tvGuestError.visibility = View.VISIBLE
        }
    }

    // PRIVACY POLICY - ENGLISH

    private fun showPrivacyPolicy() {
        AlertDialog.Builder(this)
            .setTitle("Privacy Policy")
            .setMessage(
                """
                SKETCHIDE PRO - PRIVACY POLICY

                1. Information We Collect

                Guest accounts:
                • Display name entered by the user
                • Email address entered by the user
                • Firebase account UID
                • Privacy and Terms consent records and timestamps

                Google accounts:
                • Google authentication is handled through Firebase Authentication.
                • The display name is stored in Cloud Firestore.

                2. How We Use Information

                Information is used to create and manage user profiles and provide the app's core functionality.

                3. Data Storage

                Account information is stored using Firebase Authentication and Cloud Firestore.

                4. Digital Signature

                Guest registration requires a finger-drawn mark. The signature image is not stored in Firestore. This mark does not verify your legal identity or constitute verified identity authentication.

                5. Email Address

                A guest email address is entered by the user and is not automatically verified.

                6. Account Deletion

                In-app account deletion is not currently available in this version.

                7. Sensitive Information

                Do not enter passwords, payment information, or other sensitive personal information into the app.

                This policy describes the current version of SKETCHIDE PRO and may be updated as the app develops.
                """.trimIndent()
            )
            .setPositiveButton("Close", null)
            .show()
    }

    // TERMS OF SERVICE - ENGLISH

    private fun showTermsOfService() {
        AlertDialog.Builder(this)
            .setTitle("Terms of Service")
            .setMessage(
                """
                SKETCHIDE PRO - TERMS OF SERVICE

                1. About the Service

                SKETCHIDE PRO provides a workspace for users to explore creative ideas, write code, and develop projects.

                2. Acceptable Use

                Users agree to:
                • Use the app responsibly and lawfully.
                • Respect other people's rights and privacy.
                • Avoid harmful, abusive, or unauthorized activities.
                • Take responsibility for content and projects they create or upload.

                3. User Accounts

                Users are responsible for providing accurate account information and keeping access to their accounts secure.

                4. Service Changes

                Features, design, and functionality may change as the app is updated and developed.

                5. Availability

                SKETCHIDE PRO is under development. Errors, interruptions, or temporary unavailability may occur.

                6. Agreement

                By continuing with registration, you confirm that you have read and agree to these Terms of Service.

                These terms may be updated as the app develops.
                """.trimIndent()
            )
            .setPositiveButton("Close", null)
            .show()
    }

    // GOOGLE PROFILE SETUP

    private fun showProfileSetup() {
        val binding =
            ActivityProfileSetupBinding.inflate(layoutInflater)

        profileBinding = binding
        loginBinding = null
        guestBinding = null
        mainBinding = null
        signaturePad = null

        setContentView(binding.root)

        binding.tvProfileError.visibility = View.GONE

        binding.btnContinue.setOnClickListener {
            saveProfile()
        }
    }

    private fun saveProfile() {
        val binding = profileBinding ?: return

        val displayName =
            binding.etDisplayName.text.toString().trim()

        if (displayName.isEmpty()) {
            binding.tvProfileError.text =
                "Please enter your display name."

            binding.tvProfileError.visibility = View.VISIBLE
            return
        }

        if (displayName.length > 30) {
            binding.tvProfileError.text =
                "Your display name must not exceed 30 characters."

            binding.tvProfileError.visibility = View.VISIBLE
            return
        }

        val user = auth.currentUser ?: return

        binding.btnContinue.isEnabled = false
        binding.tvProfileError.visibility = View.GONE

        val profile = hashMapOf(
            "displayName" to displayName
        )

        db.collection("users")
            .document(user.uid)
            .set(profile)
            .addOnSuccessListener {

                Log.d(TAG, "Google user profile saved")
                showHome()
            }
            .addOnFailureListener { exception ->

                Log.e(TAG, "Profile save failed", exception)

                binding.btnContinue.isEnabled = true

                binding.tvProfileError.text =
                    exception.localizedMessage
                        ?: "Unable to save profile."

                binding.tvProfileError.visibility = View.VISIBLE
            }
    }

    // HOME SCREEN

    private fun showHome() {
        val binding =
            ActivityMainBinding.inflate(layoutInflater)

        mainBinding = binding
        loginBinding = null
        profileBinding = null
        guestBinding = null
        signaturePad = null

        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->

            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            view.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )

            insets
        }
    }

    // BACK NAVIGATION

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        if (guestBinding != null) {
            showLogin()
            return
        }

        super.onBackPressed()
    }

    // CLEANUP

    override fun onDestroy() {
        loginBinding = null
        profileBinding = null
        guestBinding = null
        mainBinding = null
        signaturePad = null

        super.onDestroy()
    }
}
