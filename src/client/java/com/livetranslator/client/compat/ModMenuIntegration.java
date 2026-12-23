package com.livetranslator.client.compat;

import com.livetranslator.client.gui.ProjectSettingsScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public final class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> new ProjectSettingsScreen(parent, false);
	}
}
