package com.shizuku.uninstaller;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class adapter extends BaseAdapter {
    private final int[] data;
    private final Context mContext;

    public adapter(Context mContext, int[] data) {

        //设置adapter需要接收两个参数：上下文、int数组
        super();
        this.mContext = mContext;
        this.data = data;
    }


    //固定的写法
    public int getCount() {
        return data.length;
    }

    //固定的写法
    @Override
    public Object getItem(int position) {
        return null;
    }

    //固定的写法
    @Override
    public long getItemId(int position) {
        return position;
    }


    //此函数定义每一个item的显示
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(mContext).inflate(R.layout.r, null);
            holder = new ViewHolder();
            holder.texta = convertView.findViewById(R.id.a);
            holder.textb = convertView.findViewById(R.id.b);
            holder.imageButton = convertView.findViewById(R.id.c);
            holder.layout = convertView.findViewById(R.id.l);
            convertView.setTag(holder);
        } else {

            //对于已经加载过的item就直接使用，不需要再次加载了，这就是ViewHolder的作用
            holder = (ViewHolder) convertView.getTag();
        }

        //获得用户对于这个格子的设置
        SharedPreferences b = mContext.getSharedPreferences(String.valueOf(data[position]), 0);
        init(holder, b);
        return convertView;
    }

    static class ViewHolder {
        TextView texta;
        TextView textb;
        ImageButton imageButton;
        LinearLayout layout;
    }

    // [m1] 复制命令的统一入口（光实验室⑥-5：点击复制 / 自动复制共用）
    void copyCmd(String cmd, String tip) {
        ((ClipboardManager) mContext.getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("c", cmd));
        Toast.makeText(mContext, tip + ":\n" + cmd, Toast.LENGTH_SHORT).show();
    }

    // [m1] 保存命令的统一入口：保存 + 可选自动复制 + 刷新（光实验室⑥-5）
    void save(SharedPreferences b, ViewHolder holder, EditText content, EditText name, CheckBox cb) {
        String c = content.getText().toString();
        b.edit().putString("content", c)
                .putString("name", name.getText().toString())
                .putBoolean("shell", cb.isChecked()).apply();
        if (mContext.getSharedPreferences("data", 0).getBoolean("autocopy", false) && c.length() > 0) {
            copyCmd(c, "已保存并复制到剪贴板");
        }
        init(holder, b);
    }

    void init(ViewHolder holder, SharedPreferences b) {


        //用户是否设置了命令内容
        boolean existc = b.getString("content", null) == null || b.getString("content", null).length() == 0;

        //用户是否设置了命令名称
        boolean existn = b.getString("name", null) == null || b.getString("name", null).length() == 0;

        // [m1] 长按复制（原有行为保留），统一走 copyCmd
        holder.layout.setOnLongClickListener(existc ? null : new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                copyCmd(b.getString("content", "ls -l"), "已复制该条命令至剪贴板");
                return true;
            }
        });

        //这个点击事件是点击编辑命令
        View.OnClickListener voc = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                View v = View.inflate(mContext, R.layout.dialog, null);
                final CheckBox cb = v.findViewById(R.id.cb);
                cb.setChecked(b.getBoolean("shell", false));
                final EditText editText = v.findViewById(R.id.e);
                editText.setText(b.getString("content", null));
                final EditText editText1 = v.findViewById(R.id.a);
                editText1.setText(b.getString("name", null));

                editText.setOnKeyListener(new View.OnKeyListener() {
                    @Override
                    public boolean onKey(View view, int i, android.view.KeyEvent keyEvent) {

                        if (keyEvent.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER && keyEvent.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                            save(b, holder, editText, editText1, cb);
                        }


                        return false;
                    }
                });
                editText1.setOnKeyListener(new View.OnKeyListener() {
                    @Override
                    public boolean onKey(View view, int i, android.view.KeyEvent keyEvent) {

                        if (keyEvent.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER && keyEvent.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                            save(b, holder, editText, editText1, cb);
                        }

                        return false;
                    }
                });
                editText.requestFocus();
                editText.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        ((InputMethodManager) mContext.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(editText, 0);
                    }
                }, 200);
                new AlertDialog.Builder(mContext).setTitle("编辑命令").setView(v).setPositiveButton("完成", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        save(b, holder, editText, editText1, cb);
                    }
                }).show();
            }
        };

        //如果用户还没设置命令内容，则显示加号，否则显示运行符号
        holder.imageButton.setImageResource(existc ? R.drawable.plus : R.drawable.run);

        //如果用户还没设置命令内容，则点击时将编辑命令，否则点击将运行命令
        holder.imageButton.setOnClickListener(!existc ? new View.OnClickListener() {
            @Override
            public void onClick(View view) {

                //这里会根据用户是否勾选了降权，来执行不同的命令
                // [m1] 执行前自动去前缀（光实验室⑥-2），历史保存的带前缀命令也能直接跑
                String c = CmdUtil.strip(b.getString("content", " "));
                if (c.length() == 0) return;
                mContext.startActivity(new Intent(mContext, Exec.class).putExtra("content", b.getBoolean("shell", false) ? "whoami|grep root &> /dev/null && echo '提示:已将root降权至shell' 1>&2;" + mContext.getApplicationInfo().nativeLibraryDir + "/libchid.so 2000 " + c + " || " + c : c));
            }
        } : voc);
        holder.texta.setText(existn ? "空" : b.getString("name", "空"));
        holder.texta.setTextColor(existc ? mContext.getResources().getColor(R.color.b) : mContext.getResources().getColor(R.color.a));
        holder.textb.setText(existc ? "空" : b.getString("content", "空"));

        // [m1] 单击行为可配置（光实验室⑥-5）：开「单击条目=复制命令」后单击即复制，编辑改走运行按钮/长按
        SharedPreferences appSp = mContext.getSharedPreferences("data", 0);
        holder.layout.setOnClickListener(appSp.getBoolean("clickcopy", false) && !existc
                ? new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                copyCmd(b.getString("content", "ls -l"), "已复制该条命令至剪贴板");
            }
        } : voc);

    }

}
