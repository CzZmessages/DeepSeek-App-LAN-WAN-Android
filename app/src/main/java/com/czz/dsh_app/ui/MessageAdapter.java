package com.czz.dsh_app.ui;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.czz.dsh_app.R;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.databinding.ItemMessageBinding;

import java.util.ArrayList;
import java.util.List;

/**
 * 只渲染已完成的消息；正在流式写入的那条由 Activity 的单独 TextView 显示。
 */
public final class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.Holder> {

    private final List<ChatMessage> items = new ArrayList<>();

    public void submitList(List<ChatMessage> messages) {
        items.clear();
        if (messages != null) {
            items.addAll(messages);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemMessageBinding binding = ItemMessageBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new Holder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ChatMessage message = items.get(position);
        int roleRes;
        switch (message.getRole()) {
            case USER:
                roleRes = R.string.message_you;
                break;
            case TOOL:
                roleRes = R.string.message_tool;
                break;
            default:
                roleRes = R.string.message_assistant;
                break;
        }
        holder.binding.tvRole.setText(roleRes);
        holder.binding.tvContent.setText(message.getContent());
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {

        final ItemMessageBinding binding;

        Holder(ItemMessageBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
