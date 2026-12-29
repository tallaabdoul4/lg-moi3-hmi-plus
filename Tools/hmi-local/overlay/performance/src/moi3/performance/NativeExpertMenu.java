package moi3.performance;

import de.vw.mib.datapool.LocalListItemControl;
import de.vw.mib.graphics.Color;
import de.vw.mib.widgets.AbstractTemplateList;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.Slider;
import de.vw.mib.widgets.controller.DefaultSliderController;
import de.vw.mib.widgets.event.OutEventAdapter;
import de.vw.mib.widgets.interfaces.WidgetCloneFactory;
import de.vw.mib.widgets.models.AbstractButtonModel;
import de.vw.mib.widgets.models.DropDownModel;
import de.vw.mib.widgets.models.ListItemModel;
import de.vw.mib.widgets.models.SliderModel;
import de.vw.mib.widgets.models.StaticImageModel;
import de.vw.mib.widgets.models.TextAreaModel;
import de.vw.mib.widgets.models.ViewModel;
import de.vw.mib.widgets.models.WidgetModel;
import de.vw.mib.widgets.params.SliderParams;
import de.vw.mib.widgets.ui.SliderUI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Factory settings rows for the optional Expert model. View and list own the widget lifecycle. */
public final class NativeExpertMenu {
    private static final int ACTION=-1,CHOICE=-2,OPTION=-3,GROUP_CHOICE=-4,GROUP_OPTION=-5;

    public interface Model {
        void open(String group);
        void close();
        boolean back();
        String title();
        int revision();
        int rowCount();
        Entry entry(int index);
        void activate(int index);
        int choiceCount();
        Entry choice();
        Entry option(int index);
        void chooseDraft(int index);
        int sliderCount();
        Entry slider(int index);
        int sliderMax();
        int sliderValue(int index);
        void draftSlider(int index,int value);
        default void pollEntries() { }
        default void visibleRows(int[] rows) { }
    }

    public static final class Entry {
        final String label,value;
        final boolean enabled,selected,readOnly;

        public Entry(String label,String value,boolean enabled,boolean selected) {
            this(label,value,enabled,selected,false);
        }
        public Entry(String label,String value,boolean enabled,boolean selected,boolean readOnly) {
            this.label=label;
            this.value=value;
            this.enabled=enabled;
            this.selected=selected;
            this.readOnly=readOnly;
        }
    }

    private Model model;
    private final Model expert;
    private final NativeMonitorMenu monitor;
    private final AbstractTemplateList list;
    private final WidgetModel donor;
    private final WidgetModel optionDonor;
    private final WidgetModel groupOptionDonor;
    private final SliderModel sliderStyle;
    private final Set<Row> rows=Collections.newSetFromMap(new IdentityHashMap<Row,Boolean>());
    private final List<Row> masters=new ArrayList<>();
    final DropDownModel popup;
    final DropDownModel groupPopup;
    private final Row actions,choice,options;
    private final Row groupChoice,groupOptions;
    private boolean visible;
    private boolean returnToExpert;
    private int revision=-1;

    NativeExpertMenu(Model expert,NativeMonitorMenu monitor,AbstractTemplateList list,WidgetModel donor,DropDownModel nativePopup,WidgetCloneFactory clones) {
        this.expert=expert;
        this.monitor=monitor;
        this.model=expert==null?monitor:expert;
        this.list=list;
        this.donor=donor;
        sliderStyle=ClusterPixelControl.factorySlider();
        popup=(DropDownModel)NativeSettingsWidgets.copy(nativePopup,null,Collections.<WidgetModel,WidgetModel>emptyMap(),"HMIPlus_Expert_DropDown");
        groupPopup=monitor==null?null:(DropDownModel)NativeSettingsWidgets.copy(nativePopup,null,Collections.<WidgetModel,WidgetModel>emptyMap(),"HMIPlus_DataMonitor_Group_DropDown");
        if(groupPopup!=null){
            int width=Math.max(groupPopup.get_width(),Math.min(1410,list.get_width()));
            groupPopup.set_x(groupPopup.get_x()+groupPopup.get_width()-width);
            groupPopup.set_width(width);
            groupPopup.get_dropDownListRef().set_width(width);
        }
        optionDonor=optionTemplate(popup);
        groupOptionDonor=groupPopup==null?null:optionTemplate(groupPopup);
        options=make(OPTION);
        installOptions(popup,optionDonor,options,clones);
        groupOptions=groupPopup==null?null:make(GROUP_OPTION);
        if(groupOptions!=null)installOptions(groupPopup,groupOptionDonor,groupOptions,clones);
        for(int channel=0;channel<3;channel++)masters.add(make(channel));
        choice=make(CHOICE);
        masters.add(choice);
        groupChoice=groupPopup==null?null:make(GROUP_CHOICE);
        if(groupChoice!=null)masters.add(groupChoice);
        actions=make(ACTION);
        actions.set_limitation(-1);
        masters.add(actions);
        for(Row row:masters)row.set_availableInVariant(false);
    }

    private static WidgetModel optionTemplate(DropDownModel popup){
        for(WidgetModel child:popup.get_dropDownListRef().getChildren())if(child instanceof ListItemModel)return child;
        throw new IllegalStateException("Settings choice option template unavailable");
    }

    private static void installOptions(DropDownModel popup,WidgetModel template,Row options,WidgetCloneFactory clones){
        AbstractTemplateList list=(AbstractTemplateList)popup.get_dropDownListRef();
        List<WidgetModel> children=new ArrayList<>(Arrays.asList(list.getChildren()));
        options.set_limitation(-1);
        children.set(children.indexOf(template),options);
        list.setWidgetCloneFactory(clones);
        list.setListItemTransfer(TileSettingsPanel.authoredTransfer(null));
        list.setChildren(children.toArray(new WidgetModel[0]));
    }

    void addTo(List<WidgetModel> children) {
        if(list.is_orderInverted()) {
            List<Row> reversed=new ArrayList<>(masters);
            Collections.reverse(reversed);
            children.addAll(0,reversed);
        }else children.addAll(masters);
    }

    boolean open(String group){
        Model next=NativeMonitorMenu.GROUP.equals(group)?monitor:expert;
        if(next==null)return false;
        boolean fromExpert=visible&&model==expert&&next==monitor;
        if(visible)close();
        returnToExpert=fromExpert;
        model=next;visible=true;model.open(group);return true;
    }

    void close() {
        if(!visible)return;
        visible=false;
        returnToExpert=false;
        model.close();
        for(Row row:masters)row.set_availableInVariant(false);
        revision=-1;
    }

    boolean hasMonitor(){return monitor!=null;}
    boolean back(){
        if(model.back())return true;
        return returnToExpert&&open("");
    }
    String title(){return model.title();}

    void sync() {
        if(!visible)return;
        model.pollEntries();
        if(revision!=model.revision()) {
            revision=model.revision();
            actions.setListItemControl(new LocalListItemControl(model.rowCount()));
            options.setListItemControl(new LocalListItemControl(model.choiceCount()));
            choice.set_availableInVariant(model.choiceCount()>0);
            if(groupChoice!=null){
                int count=model==monitor?monitor.groupChoiceCount():0;
                groupOptions.setListItemControl(new LocalListItemControl(count));
                groupChoice.set_availableInVariant(count>0);
            }
            for(Row row:masters)if(row.channel!=CHOICE&&row.channel!=GROUP_CHOICE)row.set_availableInVariant(row.channel<model.sliderCount());
            list.invalidateList();
            list.setValue(0);
        }
        for(Row row:new ArrayList<>(rows))row.sync(row.index);
        if(model==monitor){
            List<Integer> indices=new ArrayList<>();
            if(list.is_visible())for(int index=Math.max(0,list.getFirstVisibleIndex());index<=list.getLastVisibleIndex();index++){
                if(list.getItemMaster(index)!=actions)continue;
                ListItemModel item=list.getItem(index);
                if(item instanceof Row)indices.add(((Row)item).index);
            }
            int[] visible=new int[indices.size()];
            for(int i=0;i<visible.length;i++)visible[i]=indices.get(i);
            model.visibleRows(visible);
        }
    }

    void dispose(){for(Row row:new ArrayList<>(rows))row.dispose();}

    private Row make(int channel) {
        Row row=new Row(this,channel);
        if(channel==OPTION||channel==GROUP_OPTION) {
            NativeSettingsWidgets.copy(channel==OPTION?optionDonor:groupOptionDonor,row,Collections.<WidgetModel,WidgetModel>emptyMap(),channel==OPTION?"HMIPlus_Expert_Option":"HMIPlus_DataMonitor_Group_Option");
            row.button=(AbstractButtonModel)NativeSettingsWidgets.find(row,"Button");
            row.text=(TextAreaModel)NativeSettingsWidgets.find(row,"Label");
            if(channel==GROUP_OPTION){
                int width=groupPopup.get_width();
                row.set_width(width);row.button.set_width(width);
                WidgetModel background=NativeSettingsWidgets.find(row,"Background");
                if(background!=null)background.set_width(width);
                row.text.set_width(width-row.text.get_x()-45);
                row.text.set_lineBreakMode(TextAreaModel.LINEBREAKMODE_CHARACTER_ON_TRUNCATION);
                row.text.set_shorten(false);
            }
        }else {
            if(channel==CHOICE||channel==GROUP_CHOICE) {
                WidgetModel originalPopup=((de.vw.mib.widgets.models.DropDownButtonModel)NativeSettingsWidgets.find(donor,"DropDownButton")).get_dropDownRef();
                NativeSettingsWidgets.copy(donor,row,Collections.singletonMap(originalPopup,(WidgetModel)(channel==CHOICE?popup:groupPopup)),channel==CHOICE?"HMIPlus_Expert_Choice":"HMIPlus_DataMonitor_Group_Choice");
            }else NativeSettingsWidgets.copyAction(donor,row,channel==ACTION?"HMIPlus_Expert_Action":"HMIPlus_Expert_Slider_"+channel);
            row.button=(AbstractButtonModel)NativeSettingsWidgets.find(row,"DropDownButton");
            row.text=(TextAreaModel)NativeSettingsWidgets.find(row,"TextLabel");
            row.value=(TextAreaModel)NativeSettingsWidgets.find(row,"CurrentBrightness");
            if(channel==GROUP_CHOICE){
                int width=row.get_width();
                int valueStart=width/6;
                row.text.set_width(valueStart-24);
                row.value.set_x(valueStart);
                row.value.set_width(width-valueStart-60);
                row.value.set_lineBreakMode(TextAreaModel.LINEBREAKMODE_CHARACTER_ON_TRUNCATION);
                row.value.set_shorten(false);
            }else if(channel!=CHOICE) {
                WidgetModel arrow=NativeSettingsWidgets.find(row,"ArrowGlowContainer");
                if(arrow!=null)arrow.set_visible(false);
                int width=row.get_width();
                row.text.set_width(Math.max(1,width*49/100));
                row.value.set_x(width/2);
                row.value.set_width(Math.max(1,width/2-50));
            }
            if(channel>=0)row.makeSlider(sliderStyle);
        }
        row.set_targetId(-1900-channel);
        row.normalHeight=row.get_height();
        row.buttonHeight=row.button.get_height();
        if(row.value!=null){
            row.valueHeight=row.value.get_height();
            row.valueY=row.value.get_y();
            row.valueLineBreak=row.value.get_lineBreakMode();
            row.valueShorten=row.value.is_shorten();
            row.valueResize=row.value.get_dynamicResizeDirection();
            row.valueDynamicSize=row.value.get_dynamicSize();
        }
        row.setListItemControl(new LocalListItemControl(1));
        rows.add(row);
        return row;
    }

    static final class Row extends ListItem {
        final NativeExpertMenu menu;
        final int channel;
        int index=-1;
        AbstractButtonModel button;
        TextAreaModel text,value;
        Slider slider;
        boolean syncing;
        int normalHeight,buttonHeight,valueHeight,valueY,valueLineBreak,valueResize,valueDynamicSize;
        boolean valueShorten,monitorLayout;

        Row(NativeExpertMenu menu,int channel){this.menu=menu;this.channel=channel;}

        Row copy(){return menu.make(channel);}

        @Override public void init(ViewModel view) {
            super.init(view);
            button.getController().addOutEventListener(action);
            if(slider!=null)slider.getController().addOutEventListener(slide);
        }

        @Override public void deInit(){removeListeners();super.deInit();}

        void dispose(){removeListeners();setListItemControl(null);menu.rows.remove(this);}

        boolean sync(int index) {
            this.index=index;
            Entry entry;
            if(channel==ACTION) {
                if(index<0||index>=menu.model.rowCount())return false;
                entry=menu.model.entry(index);
            }else if(channel==CHOICE) {
                if(menu.model.choiceCount()==0)return false;
                entry=menu.model.choice();
            }else if(channel==OPTION) {
                if(index<0||index>=menu.model.choiceCount())return false;
                entry=menu.model.option(index);
            }else if(channel==GROUP_CHOICE) {
                if(menu.model!=menu.monitor||menu.monitor.groupChoiceCount()==0)return false;
                entry=menu.monitor.groupChoice();
            }else if(channel==GROUP_OPTION) {
                if(menu.model!=menu.monitor||index<0||index>=menu.monitor.groupChoiceCount())return false;
                entry=menu.monitor.groupOption(index);
            }else {
                if(channel>=menu.model.sliderCount())return false;
                entry=menu.model.slider(channel);
            }
            boolean detail=(channel==ACTION||channel==GROUP_CHOICE)&&menu.model==menu.monitor&&
                    (entry.value.length()>32||entry.value.indexOf('\n')>=0);
            if(detail!=monitorLayout&&value!=null){
                monitorLayout=detail;
                value.set_lineBreakMode(detail?TextAreaModel.LINEBREAKMODE_CHARACTER_ON_TRUNCATION:valueLineBreak);
                value.set_shorten(detail?false:valueShorten);
                value.set_dynamicResizeDirection(detail?TextAreaModel.DYNAMICRESIZEDIRECTION_VERTICAL:valueResize);
                value.set_dynamicSize(detail?1_000_000:valueDynamicSize);
                if(!detail){value.set_height(valueHeight);value.set_y(valueY);button.set_height(buttonHeight);set_height(normalHeight);}
            }
            text.set_text(entry.label);
            if(value!=null)value.set_text(entry.value);
            if(detail&&value!=null){
                int height=Math.max(normalHeight,value.get_height()+16);
                if(get_height()!=height){button.set_height(Math.max(buttonHeight,height));set_height(height);}
                value.set_y(Math.max(valueY,(height-value.get_height())/2));
            }
            set_alpha(entry.enabled||entry.readOnly?255:125);
            if(channel<0) {
                button.set_interactive(entry.enabled);
                if(channel!=CHOICE&&channel!=GROUP_CHOICE)button.set_activated(entry.selected);
            }else {
                syncing=true;
                try {
                    slider.set_interactive(entry.enabled);
                    slider.set_valueMax(menu.model.sliderMax());
                    slider.set_value(menu.model.sliderValue(channel));
                }finally{syncing=false;}
            }
            return true;
        }

        private void makeSlider(SliderModel style) {
            button.set_interactive(false);
            int width=get_width(),height=get_height();
            SliderParams params=new SliderParams();
            params.x=width*43/100;
            params.y=10;
            params.width=Math.max(40,width*36/100);
            params.height=Math.max(40,height-20);
            params.layoutable=false;
            params.interactive=true;
            params.valueMin=0;
            params.valueMax=255;
            params.step=1;
            params.paddingMin=9;
            params.paddingMax=9;
            params.valueChangeInstantly=true;
            params.touchForwardingMode=2;
            List<WidgetModel> skin=new ArrayList<>();
            if(style!=null) {
                WidgetModel thumb=style.get_imageSliderRef();
                if(thumb instanceof StaticImageModel) {
                    StaticImageModel image=(StaticImageModel)NativeSettingsWidgets.copy(thumb,null,Collections.<WidgetModel,WidgetModel>emptyMap(),"HMIPlus_Expert_Thumb");
                    params.imageSliderRef=image;
                    skin.add(image);
                }
                WidgetModel track=NativeSettingsWidgets.find(style,"SliderBackground");
                if(track instanceof StaticImageModel) {
                    WidgetModel image=NativeSettingsWidgets.copy(track,null,Collections.<WidgetModel,WidgetModel>emptyMap(),"HMIPlus_Expert_Track");
                    image.set_width(params.width);
                    skin.add(0,image);
                }
                params.imagesSlider=style.get_imagesSlider();
                params.colorsSlider=style.get_colorsSlider();
                params.imagesProgress=style.get_imagesProgress();
                params.colorsProgress=style.get_colorsProgress();
                params.imageSliderValuePointX=style.get_imageSliderValuePointX();
                params.imageSliderValuePointY=style.get_imageSliderValuePointY();
            }
            slider=new Slider();
            slider.init(params,"HMIPlus_Expert_SliderControl",0);
            slider.setController(new DefaultSliderController());
            slider.setUI(style==null?new ClusterPixelControl.RailUI():new SliderUI());
            slider.setChildren(skin.toArray(new WidgetModel[0]));
            value.set_x(width*82/100);
            value.set_width(Math.max(1,width*17/100));
            List<WidgetModel> children=new ArrayList<>(Arrays.asList(getChildren()));
            children.add(slider);
            setChildren(children.toArray(new WidgetModel[0]));
        }

        private void removeListeners() {
            button.getController().removeOutEventListener(action);
            if(slider!=null)slider.getController().removeOutEventListener(slide);
        }

        private final OutEventAdapter action=new OutEventAdapter(){
            @Override public void outHMIEventFired(String event) {
                if(!menu.visible||menu.revision!=menu.model.revision()||!"released".equals(event)||!is_visible()||!button.is_interactive())return;
                if(channel==ACTION)menu.model.activate(index);
                else if(channel==OPTION)menu.model.chooseDraft(index);
                else if(channel==GROUP_OPTION&&menu.model==menu.monitor)menu.monitor.chooseGroup(index);
            }
        };

        private final OutEventAdapter slide=new OutEventAdapter(){
            @Override public void outIntegerEventFired(String event,int value) {
                if(menu.visible&&!syncing&&slider.is_interactive()&&"valueChanged".equals(event))menu.model.draftSlider(channel,value);
            }
        };
    }
}
