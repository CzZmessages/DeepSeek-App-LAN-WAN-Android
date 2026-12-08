package com.czz.dsh_app.ui;

import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.czz.dsh_app.R;
import com.czz.dsh_app.databinding.ItemConversationBinding;
import com.czz.dsh_app.model.ConversationSummary;

import java.util.ArrayList;
import java.util.List;

/** A 模式抽屉：本地会话列表，标题 + 相对时间 + 每行“⋮”菜单。 */
public final class ConversationAdapter extends RecyclerView.Adapter<ConversationAdapter.Holder> {

    public interface Listener {
        void onOpen(ConversationSummary conversation);

        void onMenu(ConversationSummary conversation);
    }

    private final List<ConversationSummary> items = new ArrayList<>();
    private final Listener listener;
    private String selectedId = "";

    public ConversationAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<ConversationSummary> conversations, String selectedId) {
        items.clear();
        if (conversations != null) {
            items.addAll(conversations);
        }
        this.selectedId = selectedId == null ? "" : selectedId;
        notifyDataSetChanged();
    }

    public void setSelected(String id) {
        String next = id == null ? "" : id;
        if (next.equals(selectedId)) {
            return;
        }
        String previous = selectedId;
        selectedId = next;
        for (int i = 0; i < items.size(); i++) {
            String itemId = items.get(i).getId();
            if (itemId.equals(previous) || itemId.equals(next)) {
                notifyItemChanged(i);
            }
        }
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemConversationBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ConversationSummary conversation = items.get(position);
        String title = conversation.getTitle().isEmpty()
                ? holder.binding.getRoot().getContext().getString(R.string.conversation_untitled)
                : conversation.getTitle();
        holder.binding.tvConversationTitle.setText(title);

        String when = RelativeTime.format(conversation.getUpdatedAt());
        holder.binding.tvConversationTime.setText(when);
        holder.binding.tvConversationTime.setVisibility(
                when.isEmpty() ? View.GONE : View.VISIBLE);

        boolean selected = conversation.getId().equals(selectedId);
        holder.binding.getRoot().setSelected(selected);
        holder.binding.tvConversationTitle.setTypeface(
                null, selected ? Typeface.BOLD : Typeface.NORMAL);

        holder.binding.getRoot().setOnClickListener(v -> listener.onOpen(conversation));
        holder.binding.btnConversationMore.setOnClickListener(v -> listener.onMenu(conversation));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {

        final ItemConversationBinding binding;

        Holder(ItemConversationBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
