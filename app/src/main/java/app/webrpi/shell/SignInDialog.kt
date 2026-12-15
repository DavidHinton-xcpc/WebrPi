package app.webrpi.shell

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The sign-in panel, styled like the app's other bottom sheets: a rounded
 * surface with a hairline, not a platform AlertDialog. The password field is
 * a native EditText so the system password vault can fill it.
 */
class SignInDialog(
    context: Context,
    private val target: String,
    private val canStore: Boolean,
    private val onSubmit: (password: String, remember: Boolean) -> Unit,
    private val onStore: (password: String) -> Boolean,
) : Dialog(context) {
    private lateinit var field: EditText
    private lateinit var message: TextView

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setCancelable(true)
        setCanceledOnTouchOutside(true)
        setContentView(buildContent())
    }

    private fun buildContent(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Style.dp(context, 20), Style.dp(context, 20), Style.dp(context, 20), Style.dp(context, 16))
        addView(TextView(context).apply {
            text = Strings.format(ShellLanguage.current, "signin_title", target)
            textSize = 16f
            setTextColor(Style.color(context, R.color.shell_text))
            gravity = Gravity.CENTER_HORIZONTAL
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Style.dp(context, 14)
        })
        field = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
            setAutofillHints("password")
            hint = Strings[ShellLanguage.current, "signin_hint"]
            setTextColor(Style.color(context, R.color.shell_text))
            setHintTextColor(Style.color(context, R.color.shell_muted))
            background = Style.roundedSurface(context, Style.color(context, R.color.shell_soft), Style.color(context, R.color.shell_line), 10)
            setPadding(Style.dp(context, 14), Style.dp(context, 12), Style.dp(context, 14), Style.dp(context, 12))
        }
        addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Style.dp(context, 50)))
        message = TextView(context).apply {
            text = Strings[ShellLanguage.current, "signin_help"]
            textSize = 12f
            setTextColor(Style.color(context, R.color.shell_muted))
        }
        addView(message, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Style.dp(context, 10)
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            val cancel = button(Strings[ShellLanguage.current, "cancel"]) { dismiss() }
            addView(cancel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Style.dp(context, 40)))
            if (canStore) {
                val once = button(Strings[ShellLanguage.current, "signin_once"]) {
                    submit(password(), remember = false)
                }
                addView(once, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Style.dp(context, 40)).apply {
                    marginStart = Style.dp(context, 8)
                })
            } else {
                val signIn = button(Strings[ShellLanguage.current, "signin_button"]) {
                    submit(password(), remember = false)
                }
                addView(signIn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Style.dp(context, 40)).apply {
                    marginStart = Style.dp(context, 8)
                })
            }
            if (canStore) {
                val remember = button(Strings[ShellLanguage.current, "signin_remember"]) {
                    val value = password()
                    if (value.isNotEmpty() && onStore(value)) submit(value, remember = true)
                }
                addView(remember, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Style.dp(context, 40)).apply {
                    marginStart = Style.dp(context, 8)
                })
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Style.dp(context, 16)
        })
    }

    private fun password(): String = field.text?.toString().orEmpty()

    private fun submit(password: String, remember: Boolean) {
        if (password.isEmpty()) return
        onSubmit(password, remember)
        dismiss()
    }

    private fun button(label: String, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        minWidth = 0
        minimumWidth = 0
        setPadding(Style.dp(context, 8), 0, Style.dp(context, 8), 0)
        setTextColor(Style.color(context, R.color.shell_text))
        background = Style.roundedSurface(context, Style.color(context, R.color.shell_soft), Style.color(context, R.color.shell_line), 8)
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.apply {
            setDimAmount(0.32f)
            setBackgroundDrawable(Style.roundedSurface(context, Style.color(context, R.color.shell_background), Style.color(context, R.color.shell_line), 16))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setWindowAnimations(0)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            statusBarColor = Style.color(context, R.color.shell_background)
            navigationBarColor = Style.color(context, R.color.shell_background)
        }
    }

    override fun onStart() {
        super.onStart()
        // Bottom inset is handled by the window; keep the panel off the gesture bar.
        val pad = Style.dp(context, 16)
        (findViewById<View>(android.R.id.content) ?: return).setPadding(0, 0, 0, pad)
        field.requestFocus()
    }
}
