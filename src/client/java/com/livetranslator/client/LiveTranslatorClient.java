package com.livetranslator.client;

import com.livetranslator.client.config.TranslatorConfig;
import com.livetranslator.client.gui.ExportPackScreen;
import com.livetranslator.client.gui.FindReplaceScreen;
import com.livetranslator.client.gui.GlossaryScreen;
import com.livetranslator.client.gui.ImageCropScreen;
import com.livetranslator.client.gui.ProjectSettingsScreen;
import com.livetranslator.client.gui.TranslatePopupScreen;
import com.livetranslator.client.gui.TranslationBrowserScreen;
import com.livetranslator.client.gui.UiText;
import com.livetranslator.client.lang.PackExporter;
import com.livetranslator.client.lang.ReferenceLanguageManager;
import com.livetranslator.client.lang.TranslationGlossary;
import com.livetranslator.client.lang.TranslationPackManager;
import com.livetranslator.client.lang.TranslationUndoManager;
import com.livetranslator.client.pick.ScreenTextTracker;
import com.livetranslator.client.pick.TargetResolver;
import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.ResourceReloaderKeys;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public class LiveTranslatorClient implements ClientModInitializer {
	public static final String MOD_ID = "livetranslator";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	public static final AtomicInteger TRANSLATION_VERSION = new AtomicInteger(0);

	public static TranslatorConfig config;
	public static TranslationPackManager packManager;
	public static ReferenceLanguageManager refManager;
	public static TranslationGlossary glossary;
	public static TranslationUndoManager undoManager = new TranslationUndoManager();
	public static boolean pickerMode = false;

	private record ImagePickCallbacks(Minecraft client,
									  Consumer<Path> onSelected,
									  Runnable onCancelled,
									  Consumer<String> onError) {
	}

	private static final SystemToast.SystemToastId EXPORT_TOAST_ID = new SystemToast.SystemToastId(5000L);
	private static final AtomicBoolean IMAGE_PICKER_OPEN = new AtomicBoolean(false);
	private static final AtomicReference<ImagePickCallbacks> ACTIVE_IMAGE_PICK = new AtomicReference<>(null);
	private static final List<ByteBuffer> SDL_FILTER_STRINGS = new ArrayList<>();
	private static SDL_DialogFileCallback sdlImagePickCallback;
	private static SDL_DialogFileFilter.Buffer sdlImageFilters;
	private static String screenToastMessage = null;
	private static long screenToastUntilMs = 0L;
	private static volatile boolean targetLanguageSelected = false;

	public static boolean isTargetLanguageSelected() {
		return targetLanguageSelected;
	}

	public static boolean isShowOriginalScript() {
		return config != null && config.isShowOriginalScript();
	}

	public static void toggleOriginalScript() {
		if (config != null) {
			config.setShowOriginalScript(!config.isShowOriginalScript());
		}
	}

	private static void showScreenToast(String msg) {
		screenToastMessage = msg;
		screenToastUntilMs = System.currentTimeMillis() + 2000L;
	}

	private static KeyMapping openBrowserKey;
	private static KeyMapping translateTargetKey;
	private static KeyMapping togglePickerKey;
	private static KeyMapping togglePreviewKey;

	private static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));

	@Override
	public void onInitializeClient() {
		Minecraft mc = Minecraft.getInstance();
		config = new TranslatorConfig(mc.gameDirectory.toPath());
		config.load();

		packManager = new TranslationPackManager(mc.gameDirectory.toPath(), config);
		refManager = new ReferenceLanguageManager();
		packManager.setNamespaceResolver(key -> refManager != null ? refManager.resolveNamespace(key) : null);
		// Only auto-create pack folder on disk once the user has configured a project (or if pack already exists)
		packManager.load(config.isConfigured());
		glossary = new TranslationGlossary();
		glossary.setPinnedTerms(packManager.getPinnedTerms());
		undoManager = new TranslationUndoManager();

		openBrowserKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.livetranslator.open_browser", InputConstants.KEY_K, CATEGORY));
		translateTargetKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.livetranslator.translate_target", InputConstants.KEY_J, CATEGORY));
		togglePickerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.livetranslator.toggle_picker", InputConstants.KEY_P, CATEGORY));
		togglePreviewKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.livetranslator.toggle_preview", InputConstants.KEY_L, CATEGORY));

		ClientTickEvents.END_CLIENT_TICK.register(this::onEndTick);
		ScreenEvents.AFTER_INIT.register(this::onScreenAfterInit);

		Identifier reloadId = Identifier.fromNamespaceAndPath(MOD_ID, "reference_languages");
		ResourceLoader clientResources = ResourceLoader.get(PackType.CLIENT_RESOURCES);
		clientResources.registerReloadListener(reloadId, new SimpleReloadListener<Void>() {
			@Override
			protected Void prepare(SharedState sharedState) {
				return null;
			}

			@Override
			protected void apply(Void data, SharedState sharedState) {
				Minecraft client = Minecraft.getInstance();
				if (refManager != null && client != null && config != null && packManager != null) {
					reloadReferences(client, sharedState.resourceManager());
				}
			}
		});
		clientResources.addListenerOrdering(ResourceReloaderKeys.Client.LANGUAGES, reloadId);

		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			if (packManager != null) {
				packManager.shutdown();
			}
			if (glossary != null) {
				glossary.shutdown();
			}
			if (refManager != null) {
				refManager.shutdown();
			}
			releaseSdlImagePickerResources();
		});

		LOGGER.info("Live Translator initialized. Active pack: {} ({})",
				packManager.getPackRoot(), packManager.getDisplayLabel());
	}

	public static void ensureReferencesLoaded(Minecraft client) {
		if (config != null && client != null && client.getLanguageManager() != null) {
			config.ensureDefaultReferenceLanguage(client.getLanguageManager().getSelected());
		}
		if (refManager != null && !refManager.isLoaded()) {
			reloadReferences(client);
		}
	}

	public static void reloadReferences(Minecraft client) {
		reloadReferences(client, client != null ? client.getResourceManager() : null);
	}

	public static void reloadReferences(Minecraft client, ResourceManager resourceManager) {
		if (refManager != null && client != null && config != null && packManager != null) {
			if (client.getLanguageManager() != null) {
				config.ensureDefaultReferenceLanguage(client.getLanguageManager().getSelected());
			}
			refManager.loadAll(client, resourceManager, packManager.getPackRoot(), config.getReferenceLanguages());
			rebuildGlossary();
		}
	}

	public static void applyProjectConfig(Minecraft client, String packFolder, String languageCode,
										  String languageName, String languageRegion,
										  boolean bidirectional, List<String> referenceLanguages) {
		if (packManager != null) {
			packManager.flushPendingSaves();
		}
		if (undoManager != null) {
			undoManager.clear();
		}
		config.updateProject(packFolder, languageCode, languageName, languageRegion, bidirectional, referenceLanguages);
		packManager.applyConfig(config);
		packManager.load(true);
		syncPinnedGlossary();
		try {
			packManager.updateMcmeta();
		} catch (IOException e) {
			LOGGER.error("Failed to update pack.mcmeta for {}", packManager.getPackRoot(), e);
		}
		reloadReferences(client);
	}

	public static void rebuildGlossary() {
		if (glossary != null && refManager != null && packManager != null && refManager.isLoaded()) {
			glossary.rebuildAsync(refManager, packManager);
		}
	}

	public static void syncPinnedGlossary() {
		if (glossary != null && packManager != null) {
			glossary.setPinnedTerms(packManager.getPinnedTerms());
		}
	}

	public static void openPackFolder(Path folder) {
		if (folder == null) {
			return;
		}
		Thread.ofVirtual().name("livetranslator-open-folder").start(() -> {
			try {
				if (!Files.exists(folder)) {
					Files.createDirectories(folder);
				}
				Blaze3D.openPath(folder);
			} catch (Exception e) {
				LOGGER.error("Failed to open folder {}", folder, e);
			}
		});
	}

	public static void showExportSystemToast(Minecraft client, String title, String subtitle) {
		if (client == null || client.gui == null) {
			return;
		}
		try {
			SystemToast.addOrUpdate(
					client.gui.toastManager(),
					EXPORT_TOAST_ID,
					Component.literal(title),
					Component.literal(subtitle)
			);
		} catch (Exception e) {
			LOGGER.debug("Could not display export toast: {}", e.getMessage());
		}
	}

	public static void exportActivePackAsync(Minecraft client,
											 Consumer<PackExporter.ExportResult> onSuccess,
											 Consumer<String> onError) {
		if (packManager == null) {
			if (onError != null) {
				onError.accept("No active translation pack");
			}
			return;
		}
		exportPackAsync(client, packManager.getPackRoot(), packManager.getPackFolder(),
				packManager.getLanguageCode(), onSuccess, onError);
	}

	public static void exportPackAsync(Minecraft client,
									   Path packRoot,
									   String packFolder,
									   String languageCode,
									   Consumer<PackExporter.ExportResult> onSuccess,
									   Consumer<String> onError) {
		exportPackAsync(client, packRoot, packFolder, languageCode, null, onSuccess, onError);
	}

	public static void exportPackAsync(Minecraft client,
									   Path packRoot,
									   String packFolder,
									   String languageCode,
									   Path customOutputZip,
									   Consumer<PackExporter.ExportResult> onSuccess,
									   Consumer<String> onError) {
		exportPackAsync(client, packRoot, packFolder, languageCode, customOutputZip, true, onSuccess, onError);
	}

	public static void exportPackAsync(Minecraft client,
									   Path packRoot,
									   String packFolder,
									   String languageCode,
									   Path customOutputZip,
									   boolean showSystemToast,
									   Consumer<PackExporter.ExportResult> onSuccess,
									   Consumer<String> onError) {
		Thread.ofVirtual().name("livetranslator-export-zip").start(() -> {
			try {
				PackExporter.ExportResult result;
				boolean isActivePack = packManager != null
						&& packRoot != null
						&& packManager.getPackRoot() != null
						&& packRoot.toAbsolutePath().normalize()
								.equals(packManager.getPackRoot().toAbsolutePath().normalize());
				if (isActivePack) {
					result = packManager.exportReleaseZip(customOutputZip);
				} else {
					Path outZip = (customOutputZip != null)
							? customOutputZip
							: PackExporter.defaultExportPath(packRoot, packFolder, languageCode);
					result = PackExporter.exportPack(packRoot, outZip);
					LOGGER.info("Exported clean release ZIP {} ({} files across {} namespace(s), {} bytes)",
							result.zipPath(), result.fileCount(), result.namespaceCount(), result.sizeBytes());
				}
				Runnable finish = () -> {
					if (showSystemToast) {
						showExportSystemToast(client,
								UiText.str("livetranslator.toast.export_success", "Release ZIP Exported"),
								result.zipPath().getFileName().toString());
					}
					if (onSuccess != null) {
						onSuccess.accept(result);
					}
				};
				if (client != null) {
					client.execute(finish);
				} else {
					finish.run();
				}
			} catch (Exception e) {
				LOGGER.error("Failed to export release ZIP for {}", packRoot, e);
				String errMsg = (e.getMessage() != null && !e.getMessage().isBlank())
						? e.getMessage()
						: e.getClass().getSimpleName();
				Runnable fail = () -> {
					if (showSystemToast) {
						showExportSystemToast(client,
								UiText.str("livetranslator.toast.export_failed", "ZIP Export Failed"),
								errMsg);
					}
					if (onError != null) {
						onError.accept(errMsg);
					}
				};
				if (client != null) {
					client.execute(fail);
				} else {
					fail.run();
				}
			}
		});
	}

	/**
	 * Opens the OS native file picker asynchronously via SDL3's built-in file dialog API
	 * without blocking Minecraft's render thread or spawning external shell processes.
	 */
	public static void chooseImageFileAsync(Minecraft client,
											Consumer<Path> onSelected,
											Runnable onCancelled,
											Consumer<String> onError) {
		if (!IMAGE_PICKER_OPEN.compareAndSet(false, true)) {
			return;
		}
		ImagePickCallbacks req = new ImagePickCallbacks(client, onSelected, onCancelled, onError);
		ACTIVE_IMAGE_PICK.set(req);
		Runnable openDialog = () -> {
			try {
				ensureSdlImagePickerResources();
				int props = SDLProperties.SDL_CreateProperties();
				if (props == 0) {
					throw new IllegalStateException("SDL_CreateProperties failed: " + SDLError.SDL_GetError());
				}
				try {
					SDLProperties.SDL_SetPointerProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_FILTERS_POINTER, sdlImageFilters.address());
					SDLProperties.SDL_SetNumberProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_NFILTERS_NUMBER, sdlImageFilters.remaining());
					if (client != null && client.getWindow() != null) {
						long windowHandle = client.getWindow().handle();
						if (windowHandle != 0L) {
							SDLProperties.SDL_SetPointerProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_WINDOW_POINTER, windowHandle);
						}
					}
					SDLProperties.SDL_SetBooleanProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_MANY_BOOLEAN, false);
					SDLProperties.SDL_SetStringProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_TITLE_STRING, "Choose Resource Pack Icon");
					SDLDialog.SDL_ShowFileDialogWithProperties(SDLDialog.SDL_FILEDIALOG_OPENFILE, sdlImagePickCallback, 0L, props);
				} finally {
					SDLProperties.SDL_DestroyProperties(props);
				}
			} catch (Throwable t) {
				LOGGER.error("Failed to open image file picker", t);
				ACTIVE_IMAGE_PICK.compareAndSet(req, null);
				IMAGE_PICKER_OPEN.set(false);
				if (onError != null) {
					onError.accept(UiText.str("livetranslator.error.file_picker",
							"Could not open file picker (try drag & drop instead)"));
				}
			}
		};
		if (client != null) {
			client.execute(openDialog);
		} else {
			openDialog.run();
		}
	}

	private static void ensureSdlImagePickerResources() {
		if (sdlImageFilters == null) {
			ByteBuffer imgName = MemoryUtil.memUTF8("Image Files");
			ByteBuffer imgPattern = MemoryUtil.memUTF8("png;jpg;jpeg;bmp;gif");
			ByteBuffer allName = MemoryUtil.memUTF8("All Files");
			ByteBuffer allPattern = MemoryUtil.memUTF8("*");
			SDL_FILTER_STRINGS.add(imgName);
			SDL_FILTER_STRINGS.add(imgPattern);
			SDL_FILTER_STRINGS.add(allName);
			SDL_FILTER_STRINGS.add(allPattern);

			sdlImageFilters = SDL_DialogFileFilter.calloc(2);
			sdlImageFilters.get(0).set(imgName, imgPattern);
			sdlImageFilters.get(1).set(allName, allPattern);
		}
		if (sdlImagePickCallback == null) {
			sdlImagePickCallback = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
				ImagePickCallbacks req = ACTIVE_IMAGE_PICK.getAndSet(null);
				IMAGE_PICKER_OPEN.set(false);
				if (req == null) {
					return;
				}
				Runnable finish;
				if (filelist == 0L) {
					LOGGER.error("Native image file picker failed: {}", SDLError.SDL_GetError());
					String errMsg = UiText.str("livetranslator.error.file_picker",
							"Could not open file picker (try drag & drop instead)");
					finish = () -> {
						if (req.onError() != null) {
							req.onError().accept(errMsg);
						}
					};
				} else {
					long firstPathPtr = MemoryUtil.memGetAddress(filelist);
					String chosen = firstPathPtr != 0L ? MemoryUtil.memUTF8(firstPathPtr) : null;
					if (chosen != null && !chosen.isBlank()) {
						Path selectedPath = Path.of(chosen.trim());
						finish = () -> {
							if (req.onSelected() != null) {
								req.onSelected().accept(selectedPath);
							}
						};
					} else {
						finish = () -> {
							if (req.onCancelled() != null) {
								req.onCancelled().run();
							}
						};
					}
				}
				if (req.client() != null) {
					req.client().execute(finish);
				} else {
					finish.run();
				}
			});
		}
	}

	private static void releaseSdlImagePickerResources() {
		ACTIVE_IMAGE_PICK.set(null);
		if (IMAGE_PICKER_OPEN.get()) {
			return;
		}
		if (sdlImagePickCallback != null) {
			sdlImagePickCallback.free();
			sdlImagePickCallback = null;
		}
		if (sdlImageFilters != null) {
			sdlImageFilters.free();
			sdlImageFilters = null;
		}
		for (ByteBuffer buf : SDL_FILTER_STRINGS) {
			MemoryUtil.memFree(buf);
		}
		SDL_FILTER_STRINGS.clear();
	}

	private void openBrowserOrSetup(Minecraft client, Screen parent) {
		ensureReferencesLoaded(client);
		if (!config.isConfigured()) {
			client.gui.setScreen(new ProjectSettingsScreen(parent, true));
		} else {
			client.gui.setScreen(new TranslationBrowserScreen(parent, null));
		}
	}

	private void openPopupOrSetup(Minecraft client, Screen parent, List<String> keys) {
		ensureReferencesLoaded(client);
		if (!config.isConfigured()) {
			client.gui.setScreen(new ProjectSettingsScreen(parent, keys));
		} else {
			client.gui.setScreen(new TranslatePopupScreen(parent, keys));
		}
	}

	private static boolean isTextInputFocused(Screen screen) {
		if (screen instanceof AbstractSignEditScreen) {
			return true;
		}
		GuiEventListener current = screen;
		int depth = 0;
		while (current instanceof ContainerEventHandler ceh && depth++ < 16) {
			GuiEventListener focused = ceh.getFocused();
			if (focused == null || focused == current) {
				break;
			}
			if (focused instanceof EditBox || focused instanceof MultiLineEditBox) {
				return true;
			}
			current = focused;
		}
		return false;
	}

	private void onEndTick(Minecraft client) {
		if (client.getLanguageManager() != null && packManager != null) {
			targetLanguageSelected = packManager.getLanguageCode().equals(client.getLanguageManager().getSelected());
		}

		// Load reference languages once client resources exist
		if (!refManager.isLoaded() && client.getResourceManager() != null) {
			try {
				ensureReferencesLoaded(client);
			} catch (Exception e) {
				LOGGER.debug("Deferring reference language load: {}", e.getMessage());
			}
		}

		// In-world keybinds (when no screen is open)
		if (client.gui.screen() != null) {
			return;
		}

		while (openBrowserKey.consumeClick()) {
			openBrowserOrSetup(client, null);
		}

		while (translateTargetKey.consumeClick()) {
			ensureReferencesLoaded(client);
			TargetResolver.PickResult result = TargetResolver.resolveInWorld(client);
			if (result != null) {
				openPopupOrSetup(client, null, result.keys());
			} else if (client.player != null) {
				client.player.sendOverlayMessage(UiText.text("livetranslator.overlay.no_target",
						"Live Translator: Look at a block/mob or press K for browser"));
			}
		}

		while (togglePickerKey.consumeClick()) {
			pickerMode = !pickerMode;
			if (client.player != null) {
				client.player.sendOverlayMessage(pickerMode
						? UiText.text("livetranslator.overlay.picker_on",
								"Click-To-Translate Mode ON (open any menu to click text)")
						: UiText.text("livetranslator.overlay.picker_off",
								"Click-To-Translate Mode OFF"));
			}
		}

		while (togglePreviewKey.consumeClick()) {
			packManager.togglePreview();
			if (client.player != null) {
				client.player.sendOverlayMessage(packManager.isPreviewEnabled()
						? UiText.text("livetranslator.overlay.preview_on", "%s Preview: ON", packManager.getDisplayLabel())
						: UiText.text("livetranslator.overlay.preview_off", "%s Preview: OFF", packManager.getDisplayLabel()));
			}
		}
	}

	private void onScreenAfterInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight) {
		if (screen instanceof TranslatePopupScreen
				|| screen instanceof TranslationBrowserScreen
				|| screen instanceof ProjectSettingsScreen
				|| screen instanceof FindReplaceScreen
				|| screen instanceof GlossaryScreen
				|| screen instanceof ExportPackScreen
				|| screen instanceof ImageCropScreen) {
			return;
		}

		ScreenEvents.beforeExtract(screen).register((s, graphics) -> {
			ScreenTextTracker.setTrackingEnabled(true);
			ScreenTextTracker.beginFrame();
		});

		ScreenEvents.afterExtract(screen).register((s, graphics) -> {
			ScreenTextTracker.setTrackingEnabled(false);
			if (pickerMode) {
				renderPickerOverlay(client, s, graphics);
			} else if (screenToastMessage != null && System.currentTimeMillis() < screenToastUntilMs) {
				int tw = client.font.width(screenToastMessage) + 16;
				int tx = (s.width - tw) / 2;
				graphics.fill(tx, 6, tx + tw, 22, 0xE6142A22);
				graphics.outline(tx, 6, tw, 16, 0xFF7CE8B5);
				graphics.centeredText(client.font, screenToastMessage, s.width / 2, 10, 0xFFE6FFF2);
			}
		});

		ScreenKeyboardEvents.allowKeyPress(screen).register((s, keyEvent) -> {
			if (pickerMode && keyEvent.isEscape()) {
				pickerMode = false;
				return false;
			}
			if (isTextInputFocused(s) && !keyEvent.hasControlDown()) {
				return true;
			}

			if (openBrowserKey.matches(keyEvent)) {
				pickerMode = false;
				openBrowserOrSetup(client, s);
				return false;
			}
			if (translateTargetKey.matches(keyEvent)) {
				ensureReferencesLoaded(client);
				double mx = client.mouseHandler.getScaledXPos(client.getWindow());
				double my = client.mouseHandler.getScaledYPos(client.getWindow());
				TargetResolver.PickResult result = TargetResolver.resolveOnScreen(client, s, mx, my);
				if (result != null) {
					pickerMode = false;
					openPopupOrSetup(client, s, result.keys());
					return false;
				}
				return true;
			}
			if (togglePickerKey.matches(keyEvent)) {
				pickerMode = !pickerMode;
				return false;
			}
			if (togglePreviewKey.matches(keyEvent)) {
				packManager.togglePreview();
				boolean on = packManager.isPreviewEnabled();
				String label = packManager.getDisplayLabel();
				showScreenToast(on
						? UiText.str("livetranslator.overlay.preview_on", "%s Preview: ON", label)
						: (targetLanguageSelected
								? UiText.str("livetranslator.overlay.preview_off_en", "%s Preview: OFF (showing EN)", label)
								: UiText.str("livetranslator.overlay.preview_off", "%s Preview: OFF", label)));
				try {
					s.resize(scaledWidth, scaledHeight);
				} catch (Exception ignored) {
				}
				return false;
			}
			return true;
		});

		ScreenMouseEvents.allowMouseClick(screen).register((s, mouseEvent) -> {
			if (!pickerMode || !mouseEvent.isLeftMouse()) {
				return true;
			}
			ensureReferencesLoaded(client);
			TargetResolver.PickResult result = TargetResolver.resolveOnScreen(client, s, mouseEvent.x(), mouseEvent.y());
			if (result != null) {
				pickerMode = false;
				openPopupOrSetup(client, s, result.keys());
				return false;
			}
			return true;
		});
	}

	private void renderPickerOverlay(Minecraft client, Screen screen, GuiGraphicsExtractor graphics) {
		double mx = client.mouseHandler.getScaledXPos(client.getWindow());
		double my = client.mouseHandler.getScaledYPos(client.getWindow());
		TargetResolver.PickResult hit = TargetResolver.resolveOnScreen(client, screen, mx, my);

		String banner = UiText.str("livetranslator.picker.banner",
				"CLICK-TO-TRANSLATE MODE — Click any text to translate  |  P or ESC to exit");
		int bw = client.font.width(banner) + 16;
		int bx = (screen.width - bw) / 2;
		graphics.fill(bx, 4, bx + bw, 20, 0xE6142A22);
		graphics.outline(bx, 4, bw, 16, 0xFF7CE8B5);
		graphics.centeredText(client.font, banner, screen.width / 2, 8, 0xFF7CE8B5);

		if (hit != null && hit.hasBounds()) {
			int x1 = hit.x() - 2;
			int y1 = hit.y() - 2;
			int w = hit.width() + 4;
			int h = hit.height() + 4;
			graphics.fill(x1, y1, x1 + w, y1 + h, 0x447CE8B5);
			graphics.outline(x1, y1, w, h, 0xFF7CE8B5);

			String tag = hit.primaryKey();
			if (refManager != null && refManager.isLoaded()) {
				String ns = refManager.resolveNamespace(tag);
				if (ns != null && !ReferenceLanguageManager.VANILLA_NAMESPACE.equals(ns)) {
					tag = "[" + ns + "] " + tag;
				}
			}
			if (hit.keys().size() > 1) {
				tag += " (+" + (hit.keys().size() - 1) + ")";
			}
			int tw = client.font.width(tag) + 8;
			int tx = Math.max(2, Math.min(screen.width - tw - 2, x1));
			int ty = (y1 >= 18) ? (y1 - 14) : (y1 + h + 2);
			graphics.fill(tx, ty, tx + tw, ty + 13, 0xEE111820);
			graphics.outline(tx, ty, tw, 13, 0xFF7CE8B5);
			graphics.text(client.font, tag, tx + 4, ty + 3, 0xFFE6FFF2);
		}
	}
}
