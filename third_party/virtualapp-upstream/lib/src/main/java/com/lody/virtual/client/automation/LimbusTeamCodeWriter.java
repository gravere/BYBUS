package com.lody.virtual.client.automation;

/** Commit text to one verified Unity dialog. Never log the code or exception message. */
public final class LimbusTeamCodeWriter {
    private LimbusTeamCodeWriter() {}

    public interface Editor {
        boolean current();
        CharSequence read();
        void replace(String code);
        void done();
    }

    public static String commit(Editor editor,String code) {
        if(editor==null||code==null||code.isEmpty()||code.length()>8192||!code.matches("[A-Za-z0-9+/=]+"))
            return "team_code_invalid";
        String failure="team_code_editor_changed";
        try {
            if(!editor.current())return failure;
            CharSequence initial=editor.read();
            if(initial==null)return failure;
            // A user edit or a different prefilled code is not ours to clear.
            if(!code.contentEquals(initial)) {
                if(initial.length()!=0)return "team_code_occupied";
                failure="team_code_write_failed";
                editor.replace(code);
            }
            failure="team_code_editor_changed";
            if(!editor.current())return failure;
            failure="team_code_readback_failed";
            if(!code.contentEquals(editor.read()))return failure;
            failure="team_code_done_failed";
            editor.done();
            // Only the IME submission is acknowledged here. The game's TMP
            // field must independently match before applying the formation.
            return "delivered";
        } catch(RuntimeException ignored) {
            return failure;
        }
    }
}
