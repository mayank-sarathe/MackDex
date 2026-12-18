package io.github.mackdex.adapters

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.TextView
import androidx.preference.PreferenceManager
import io.github.mackdex.R
import io.github.mackdex.models.Action
import io.github.mackdex.utils.ColorUtils


class AppActionsAdapter(private val context: Context, actions: ArrayList<Action>) : ArrayAdapter<Action>(context, R.layout.context_menu_entry, actions) {
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        var convertView = convertView
        val action = getItem(position)
        if (convertView == null) convertView = LayoutInflater.from(context).inflate(R.layout.context_menu_entry, null)
        val icon = convertView!!.findViewById<ImageView>(R.id.menu_entry_iv)
        val text = convertView.findViewById<TextView>(R.id.menu_entry_tv)
        ColorUtils.applySecondaryColor(context, PreferenceManager.getDefaultSharedPreferences(context), icon)
        text.text = action!!.text
        // Plain text menus pass no icon.
        icon.visibility = if (action.icon == 0) View.GONE else View.VISIBLE
        if (action.icon != 0) icon.setImageResource(action.icon)
        return convertView
    }
}
