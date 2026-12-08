package com.czz.dsh_app.ui;

import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.czz.dsh_app.databinding.ItemSessionBinding;
import com.czz.dsh_app.model.DshSessionSummary;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

/**
 * 抽屉里的会话列表：只负责展示与选中态，点击回调交给 Activity。
 */
public final class DrawerSessionAdapter extends RecyclerView.Adapter<DrawerSessionAdapter.Holder> {

    public interface OnSessionClickListener {
        void onSessionClick(DshSessionSummary session);
    }

    private final List<DshSessionSummary> items = new ArrayList<>();
    private final OnSessionClickListener listener;
    private String selectedSessionId = "";

    public DrawerSessionAdapter(OnSessionClickListener listener) {
        this.listener = listener;
    }

    public void submitList(List<DshSessionSummary> sessions, String selectedSessionId) {
        items.clear();
        if (sessions != null) {
            items.addAll(sessions);
        }
        this.selectedSessionId = selectedSessionId == null ? "" : selectedSessionId;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemSessionBinding binding = ItemSessionBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new Holder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        DshSessionSummary session = items.get(position);
        String title = session.getTitle().isEmpty() ? session.getSessionId() : session.getTitle();
        if (session.isRunning()) {
            title = title + " · 运行中";
        }
        holder.binding.tvSessionTitle.setText(title);
        String when = RelativeTime.format(session.getUpdatedAt());
        holder.binding.tvSessionTime.setText(when);
        holder.binding.tvSessionTime.setVisibility(
                when.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        holder.binding.tvSessionTime.setTextColor(MaterialColors.getColor(holder.itemView,
                com.google.android.material.R.attr.colorOnSurfaceVariant));

        boolean selected = session.getSessionId().equals(selectedSessionId);
        holder.binding.tvSessionTitle.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        int color = selected
                ? MaterialColors.getColor(holder.itemView,
                        com.google.android.material.R.attr.colorPrimary)
                : MaterialColors.getColor(holder.itemView,
                        com.google.android.material.R.attr.colorOnSurface);
        holder.binding.tvSessionTitle.setTextColor(color);
        holder.itemView.setOnClickListener(v -> listener.onSessionClick(session));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {

        final ItemSessionBinding binding;

        Holder(ItemSessionBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
