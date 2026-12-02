package com.observerkei.swipekill.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.observerkei.swipekill.R
import com.observerkei.swipekill.data.AppInfo
import com.observerkei.swipekill.databinding.ItemAppBinding
import java.util.Locale
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow

class AppListAdapter(
    private val onItemClick: (AppInfo) -> Unit,
    private val isSelected: (String) -> Boolean
) : ListAdapter<AppInfo, AppListAdapter.ViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_SELECTION }) {
            // Checkbox only — icon, name and counters stay untouched (no flicker)
            holder.bindSelection(getItem(position))
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    /** Re-read checkbox state for every visible row without rebinding anything else. */
    fun refreshSelection() {
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
    }

    inner class ViewHolder(private val binding: ItemAppBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bindSelection(item: AppInfo) {
            binding.checkBox.isChecked = isSelected(item.packageName)
        }

        fun bind(item: AppInfo) {
            binding.appName.text = item.applicationName
            binding.packageName.text = item.packageName
            binding.appIcon.setImageDrawable(item.icon)
            binding.checkBox.isChecked = isSelected(item.packageName)

            if (item.killCount > 0) {
                binding.killCount.visibility = View.VISIBLE
                binding.killCount.text = formatKillCount(item.killCount)
                binding.killCount.setOnClickListener {
                    val msg = binding.root.context.getString(
                        R.string.kill_count_toast,
                        item.applicationName,
                        item.killCount
                    )
                    Toast.makeText(binding.root.context, msg, Toast.LENGTH_SHORT).show()
                }
            } else {
                binding.killCount.visibility = View.GONE
                binding.killCount.setOnClickListener(null)
            }

            binding.root.setOnClickListener {
                onItemClick(item)
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) {
                    notifyItemChanged(position, PAYLOAD_SELECTION)
                }
            }
        }
    }

    companion object {
        private const val PAYLOAD_SELECTION = "selection"

        private val DiffCallback = object : DiffUtil.ItemCallback<AppInfo>() {
            override fun areItemsTheSame(old: AppInfo, new: AppInfo) =
                old.packageName == new.packageName

            override fun areContentsTheSame(old: AppInfo, new: AppInfo) = old == new
        }

        /**
         * 0 hidden by caller; 1..999 as-is; 1000+ -> 1k / 1.1k / 12k / 1.2M ...
         */
        fun formatKillCount(count: Int): String {
            if (count < 1000) return count.toString()
            val units = arrayOf("", "k", "M", "B")
            val exp = (ln(count.toDouble()) / ln(1000.0)).toInt().coerceAtMost(units.lastIndex)
            val value = count / 1000.0.pow(exp.toDouble())
            val formatted = if (value >= 10 || floor(value) == value) {
                String.format(Locale.US, "%.0f", value)
            } else {
                String.format(Locale.US, "%.1f", value)
            }
            return formatted + units[exp]
        }
    }
}
