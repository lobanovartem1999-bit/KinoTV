package tv.kino.app;

import android.app.*;
import android.content.*;
import android.text.*;
import android.widget.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Profiles {
    private final Activity a;
    private final SharedPreferences prefs;
    final int id;
    Profiles(Activity a){
        this.a=a;
        prefs=a.getSharedPreferences("profiles",0);
        id=prefs.getInt("current",0);
    }
    static String history(Context a){
        int id=a.getSharedPreferences("profiles",0).getInt("current",0);
        return id==0?"history":"history-"+id;
    }
    String name(int n){return n<0?"Дети":prefs.getString("name"+n,"Основной");}
    private void select(int n){
        if(n==id)return;
        prefs.edit().putInt("current",n).apply();
        a.recreate();
    }
    void menu(){
        if(id<0){pin(false);return;}
        int count=prefs.getInt("count",1);
        String[] names=new String[count+1];
        for(int i=0;i<count;i++)names[i]=name(i);
        names[count]="+ Новый профиль";
        new AlertDialog.Builder(a).setTitle("Кто смотрит?").setItems(names,(d,i)->{
            if(i<count){select(i);return;}
            EditText field=new EditText(a);field.setSingleLine();
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
            new AlertDialog.Builder(a).setTitle("Имя профиля").setView(field)
                .setPositiveButton("Создать",(v,k)->{
                    String name=field.getText().toString().trim();
                    if(name.isEmpty()||Arrays.asList(names).contains(name)){note("Нужно уникальное имя");return;}
                    prefs.edit().putInt("count",count+1).putString("name"+count,name).apply();
                    select(count);
                }).setNegativeButton("Отмена",null).show();
        }).show();
    }
    void child(){
        if(id<0)return;
        prefs.edit().putInt("adult",id).apply();
        if(prefs.contains("pin"))select(-1);else pin(true);
    }
    private void note(String s){Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
    private void pin(boolean setup){
        if(System.currentTimeMillis()<prefs.getLong("wait",0)){note("Повторите через минуту");return;}
        EditText field=new EditText(a);
        field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        new AlertDialog.Builder(a).setTitle(setup?"Задайте PIN для выхода":"Введите PIN взрослого")
          .setMessage("От 4 до 6 цифр").setView(field).setPositiveButton("OK",(d,i)->{
            String value=field.getText().toString();
            if(!value.matches("[0-9]{4,6}")){note("Нужно 4–6 цифр");return;}
            try{
                byte[] salt=new byte[16];
                if(setup)new java.security.SecureRandom().nextBytes(salt);
                else salt=Base64.getDecoder().decode(prefs.getString("salt",""));
                byte[] hash=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(new PBEKeySpec(value.toCharArray(),salt,120000,256)).getEncoded();
                if(setup)prefs.edit().putString("salt",Base64.getEncoder().encodeToString(salt))
                    .putString("pin",Base64.getEncoder().encodeToString(hash)).apply();
                else if(!java.security.MessageDigest.isEqual(hash,Base64.getDecoder().decode(prefs.getString("pin","")))){
                    int n=prefs.getInt("tries",0)+1;
                    prefs.edit().putInt("tries",n%5).putLong("wait",n>=5?System.currentTimeMillis()+60000:0).apply();
                    note("Неверный PIN");return;
                }
                prefs.edit().remove("tries").apply();
                select(setup?-1:prefs.getInt("adult",0));
            }catch(Exception e){note("Ошибка проверки PIN");}
          }).setNegativeButton("Отмена",null).show();
    }
}
