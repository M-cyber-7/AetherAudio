package aether;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One separation model as reported by the engine's "scan" command. */
public final class Model {
    public final Map<String, Object> raw;
    public final String id, name, path, kind, label, warning;
    public final double sizeMb;
    public final List<String> stems = new ArrayList<>();
    public final List<String> files = new ArrayList<>();      // every file that belongs to this model

    public Model(Map<String, Object> raw) {
        this.raw = raw;
        id = Json.str(raw.get("id"), "");
        name = Json.str(raw.get("name"), id);
        path = Json.str(raw.get("path"), "");
        kind = Json.str(raw.get("kind"), "");
        label = Json.str(raw.get("label"), "");
        warning = Json.str(raw.get("warning"), "");
        sizeMb = Json.num(raw.get("sizeMb"), 0);
        for (Object s : Json.list(raw.get("stems"))) stems.add(String.valueOf(s));
        for (Object f : Json.list(raw.get("files"))) files.add(String.valueOf(f));
    }

    public boolean usable() {
        return !warning.startsWith("!");
    }

    public String warningText() {
        return warning.startsWith("!") ? warning.substring(1) : warning;
    }

    @Override
    public String toString() {
        return name;
    }
}
