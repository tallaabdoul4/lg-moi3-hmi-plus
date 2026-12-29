package moi3.performance;

import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.font.FontAttribs;
import de.vw.mib.graphics.image.Image;
import de.vw.mib.properties.values.SpellerData;
import de.vw.mib.skin.SkinImagePool;
import de.vw.mib.widgets.*;
import de.vw.mib.widgets.controller.DefaultPushButtonController;
import de.vw.mib.widgets.controller.DefaultSpellerController;
import de.vw.mib.widgets.event.OutEventAdapter;
import de.vw.mib.widgets.interfaces.WidgetCloneFactory;
import de.vw.mib.widgets.interfaces.WidgetCloneable;
import de.vw.mib.widgets.models.*;
import de.vw.mib.widgets.params.*;
import de.vw.mib.widgets.speller.alphabet.SpellerElement;
import de.vw.mib.widgets.ui.*;
import java.util.Arrays;
import java.util.function.Consumer;

/** Factory free-text Speller, including the stock alphabet resources and native key controller. */
final class NativeMonitorKeyboard extends Container {
    private final AbstractTemplateList list;
    private final Speller speller = new Speller();
    private final TextArea preview;
    private final FontAttribs font;
    private final SkinImagePool images;
    private final int skin;
    private Consumer<String> apply;
    private String text = "";
    private int cursor;

    NativeMonitorKeyboard(AbstractTemplateList list, WidgetModel donor, int width, int height, SkinImagePool images) {
        this.list = list;
        this.images=images;
        skin=de.vw.mib.widgets.internal.ServiceManager.configurationManager.getCurrentSkinId();
        TextAreaModel label = (TextAreaModel)NativeSettingsWidgets.find(donor, "TextLabel");
        font = new FontAttribs(label.get_font());
        ContainerParams panel = new ContainerParams();
        panel.width = width; panel.height = height; panel.visible = false; panel.layoutable = false;
        init(panel, "HMIPlus_DataMonitor_Keyboard", 0); setUI(new ContainerUI());

        SpellerParams params = new SpellerParams();
        // The supplier setup alphabet extends to y=653; keep its final key row
        // above the fixed desktop dock while leaving the factory Back button usable.
        params.width = width; params.height = height; params.y=-70; params.layoutable = false;
        params.mode = AbstractSpellerModel.MODE_FREE;
        params.shiftMode = AbstractSpellerModel.SHIFTMODE_MANUAL;
        // The standard widget delivers key events to this page's local search buffer.
        // No factory application's unified speller binding is shared with the monitor.
        params.bindingId = "";
        params.charMax = 80; params.charMin = 0; params.okEnabled = true;
        params.alphabetList = new String[]{"GENERIC_SETUP_FREE_QWERTY", "GENERIC_SETUP_FREE_Alt1", "GENERIC_SETUP_FREE_Alt2"};
        params.alphabetMapping = new int[AbstractSpellerModel.ALPHABET_MAPPING_INDEX_COUNT_ABSTRACT_SPELLER];
        params.alphabetMapping[AbstractSpellerModel.ALPHABET_MAPPING_INDEX_123] = 1;
        params.alphabetMapping[AbstractSpellerModel.ALPHABET_MAPPING_INDEX_SPC] = 2;
        params.spellerData = new SpellerData();
        params.spellerData.setAvailableCharacters(SpellerData.AVAILABLE_CHARACTERS_ALL);
        speller.init(params,"HMIPlus_DataMonitor_Speller",0);
        speller.setUI(new SpellerUI());
        speller.setController(new DefaultSpellerController());
        String[] names={"Template1","Template2","Template3","Template4","Template5","Template_LANG","Template_Sub"};
        WidgetModel[] templates=new WidgetModel[names.length];
        for(int i=0;i<names.length;i++)templates[i]=key(names[i]);
        speller.setChildren(templates);
        speller.setWidgetCloneFactory(new WidgetCloneFactory() {
            public WidgetCloneable createWidgetCloneable(WidgetCloneable source) {
                return key(((SpellerButtonModel)source).get_templateName());
            }
            public void destroyWidgetCloneable(WidgetCloneable widget) { }
        });
        speller.getController().addOutEventListener(new OutEventAdapter() {
            @Override public void outSpellerEventFired(String event, String value, int position, int start, int end) {
                if (!isOpen()) return;
                switch (event) {
                    case "keyPressed": case "keyLongPressed":
                        int from = Math.max(0, Math.min(start == end ? position : start, text.length()));
                        int to = Math.max(from, Math.min(start == end ? position : end, text.length()));
                        if (value != null && text.length() - (to - from) + value.length() <= 80) {
                            text = text.substring(0, from) + value + text.substring(to); cursor = from + value.length();
                        }
                        break;
                    case "deleted": erase(); break;
                    case "longDeleted": text = ""; cursor = 0; break;
                    case "okPressed": submit(); return;
                    default: return;
                }
                updateText();
            }
        });
        preview = text("SearchText", "", 286, 97, Math.max(300,width-521), 86);
        Button delete = action("Delete", "Delete", width-235, 97, 150, 86, () -> { erase(); updateText(); });
        setChildren(new WidgetModel[]{speller, preview, delete});
    }

    private SpellerButton key(String template) {
        TextArea label = text(template + "_Text", "", 0, 0, 120, 92);
        SpellerButtonParams params = new SpellerButtonParams();
        params.width = 120; params.height = 92; params.layoutable = false;
        params.templateName = template; params.textFromAlphabetEnabled = true; params.interactive = true;
        params.colorsBackground = colors(new Color(0xFF202020));
        params.textColors = colors(Color.WHITE);
        params.textAreaRefs = new TextAreaModel[]{label};
        StaticImage background=null;
        if(images!=null){
            // These are the image-state arrays used by the supplier Sgasfm key templates.
            int base="Template_Sub".equals(template)?1517:1519;
            Image[] states=images.getImageArray(base+(skin==3?4:0));
            if(states!=null&&states.length>AbstractButtonModel.VISUAL_STATE_ENABLED_INTERACTIVE_DEACTIVATED_DESELECTED_RELEASED){
                StaticImageParams imageParams=new StaticImageParams();
                imageParams.width=120;imageParams.height=92;imageParams.layoutable=false;
                imageParams.image=states[AbstractButtonModel.VISUAL_STATE_ENABLED_INTERACTIVE_DEACTIVATED_DESELECTED_RELEASED];
                background=new StaticImage();background.init(imageParams,"DataMonitor_KeyBackground",0);background.setUI(new StaticImageUI());
                params.imageBackgroundRef=background;params.imagesBackground=states;
                params.colorsBackground=colors(new Color(0));
            }
        }
        SpellerButton button = new NativeKey(label,background);
        button.init(params,"DataMonitor_"+template,0); button.setUI(new SpellerButtonUI());
        button.setController(new DefaultPushButtonController());
        button.setChildren(background==null?new WidgetModel[]{label}:new WidgetModel[]{background,label});
        return button;
    }

    private static final class NativeKey extends SpellerButton {
        private final TextArea label;
        private final StaticImage background;
        NativeKey(TextArea label,StaticImage background){this.label=label;this.background=background;}
        @Override public void setSpellerElement(SpellerElement element){
            super.setSpellerElement(element);
            if(label==null)return;
            label.set_width(get_width());label.set_height(get_height());
            if(background!=null){background.set_width(get_width());background.set_height(get_height());}
            String caption=label.get_text();
            if(element!=null&&(caption==null||caption.isEmpty())&&"Template3".equals(get_templateName())){
                caption="Space";label.set_text(caption);
            }
            label.set_visible(element!=null&&caption!=null&&!caption.isEmpty());
        }
    }

    private Button action(String name, String caption, int x, int y, int width, int height, Runnable action) {
        TextArea label = text(name + "_Text",caption,0,0,width,height);
        ButtonParams params = new ButtonParams();
        params.x=x; params.y=y; params.width=width; params.height=height; params.layoutable=false; params.interactive=true;
        params.colorsBackground=colors(new Color(0xFF202020)); params.textColors=colors(Color.WHITE);
        params.textAreaRefs=new TextAreaModel[]{label};
        Button button = new Button(); button.init(params,"DataMonitor_"+name,0);
        button.setUI(new ButtonUI()); button.setController(new DefaultPushButtonController());
        button.setChildren(new WidgetModel[]{label});
        button.getController().addOutEventListener(new OutEventAdapter(){public void outHMIEventFired(String event){if("released".equals(event)&&isOpen())action.run();}});
        return button;
    }

    private TextArea text(String name,String value,int x,int y,int width,int height) {
        TextAreaParams params=new TextAreaParams(); params.x=x;params.y=y;params.width=width;params.height=height;
        params.text=value;params.font=new FontAttribs(font);params.layoutable=false;
        params.alignmentHorizontal=1;params.alignmentVertical=1;params.colorForeground=Color.WHITE;
        TextArea result=new TextArea();result.init(params,"DataMonitor_"+name,0);result.setUI(new TextAreaUI());return result;
    }

    private static Color[] colors(Color color) {
        Color[] result=new Color[AbstractButtonModel.VISUAL_STATE_COUNT]; Arrays.fill(result,color); return result;
    }
    private void erase() { if(cursor>0){text=text.substring(0,cursor-1)+text.substring(cursor);cursor--;} }
    private void updateText() {
        SpellerData data=new SpellerData(); SpellerData.initTextAndCursor(data,text);
        data.setAvailableCharacters(SpellerData.AVAILABLE_CHARACTERS_ALL);data.setCursorPosition(cursor);
        data.setSelectionStart(cursor);data.setSelectionEnd(cursor);
        speller.set_spellerData(data); preview.set_text(text+"_");
    }
    private void submit() { Consumer<String> listener=apply;String query=text;dismiss();if(listener!=null)listener.accept(query); }
    boolean isOpen() { return apply!=null; }
    void open(String initial,Consumer<String> listener) {
        text=initial;cursor=text.length();apply=listener;updateText();list.set_visible(false);set_visible(true);
    }
    void dismiss() { if(!isOpen())return;apply=null;set_visible(false);list.set_visible(true); }
}
