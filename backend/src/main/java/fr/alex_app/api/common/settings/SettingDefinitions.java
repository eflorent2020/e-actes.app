package fr.alex_app.api.common.settings;

import java.util.List;

/** Implemented by each module that has runtime settings; AppSettings collects every bean. */
public interface SettingDefinitions {

    List<SettingDefinition> definitions();
}
