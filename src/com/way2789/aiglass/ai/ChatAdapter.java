package com.way2789.aiglass.ai;

import android.content.Context;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import com.way2789.aiglass.R;

import java.util.List;

/** v1.7: two-view-type adapter for the API mode chat (user right accent bubble / Gemini left glass bubble). */
public class ChatAdapter extends BaseAdapter {

    private static final int TYPE_USER = 0;
    private static final int TYPE_GEMINI = 1;

    private final LayoutInflater inflater;
    private final List<ChatMessage> items;

    public ChatAdapter(Context context, List<ChatMessage> items) {
        this.inflater = LayoutInflater.from(context);
        this.items = items;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public ChatMessage getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position).role == ChatMessage.ROLE_USER ? TYPE_USER : TYPE_GEMINI;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ChatMessage msg = getItem(position);
        if (msg.role == ChatMessage.ROLE_USER) {
            UserHolder holder;
            if (convertView == null) {
                convertView = inflater.inflate(R.layout.item_chat_user, parent, false);
                holder = new UserHolder(convertView);
                convertView.setTag(holder);
            } else {
                holder = (UserHolder) convertView.getTag();
            }
            holder.bind(msg);
        } else {
            GeminiHolder holder;
            if (convertView == null) {
                convertView = inflater.inflate(R.layout.item_chat_gemini, parent, false);
                holder = new GeminiHolder(convertView);
                convertView.setTag(holder);
            } else {
                holder = (GeminiHolder) convertView.getTag();
            }
            holder.bind(msg);
        }
        return convertView;
    }

    private static class UserHolder {
        final ImageView photo;
        final TextView text;

        UserHolder(View view) {
            photo = view.findViewById(R.id.ivChatPhoto);
            text = view.findViewById(R.id.tvChatText);
        }

        void bind(ChatMessage msg) {
            text.setText(msg.text == null ? "" : msg.text);
            if (msg.photoUri != null && !msg.photoUri.isEmpty()) {
                photo.setVisibility(View.VISIBLE);
                try {
                    photo.setImageURI(null);
                    photo.setImageURI(Uri.parse(msg.photoUri));
                    if (photo.getDrawable() == null) photo.setVisibility(View.GONE);
                } catch (Exception e) {
                    photo.setVisibility(View.GONE);
                }
            } else {
                photo.setImageDrawable(null);
                photo.setVisibility(View.GONE);
            }
        }
    }

    private static class GeminiHolder {
        final TextView text;
        final TextView latency;

        GeminiHolder(View view) {
            text = view.findViewById(R.id.tvChatText);
            latency = view.findViewById(R.id.tvChatLatency);
        }

        void bind(ChatMessage msg) {
            text.setText(msg.text == null ? "" : msg.text);
            if (msg.latencyLabel != null && !msg.latencyLabel.isEmpty() && !msg.pending) {
                latency.setVisibility(View.VISIBLE);
                latency.setText("⚡ " + msg.latencyLabel);
            } else {
                latency.setVisibility(View.GONE);
            }
        }
    }
}
