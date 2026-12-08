package medipharm.controllers;

import medipharm.models.User;
import medipharm.services.OverviewService;
import medipharm.util.AppLogger;
import medipharm.util.DominoLoading;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.chart.*;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class OverviewController implements UserAwareController {
    private static final String[] CATEGORY_COLORS = {
        "#3478C8", "#21A179", "#E5A23B", "#9367C6", "#D65A65",
        "#36A6B5", "#8A9A42", "#D17B42", "#64748B", "#B45A9A"
    };

    @FXML private Label salesTodayLabel,transactionsLabel,medicineCountLabel,lowStockLabel,expiryLabel,patientsLabel,unitsLabel;
    @FXML private Label profitTodayLabel,uncostedTodayLabel;
    @FXML private VBox salesCard,transactionsCard,medicinesCard,lowStockCard,expiryCard,patientsCard,unitsCard,profitCard,uncostedCard;
    @FXML private ListView<String> recentSalesList,topMedicinesList,expiryAlertsList;
    @FXML private BarChart<String,Number> salesTrendChart;
    @FXML private PieChart categoryChart;
    @FXML private HBox categoryLegend;

    @Override public void setUser(User user) { refresh(); }
    @FXML public void initialize() {
        Platform.runLater(this::animateMetricCards);
    }
    @FXML private void handleRefresh() { refresh(); }

    private void animateMetricCards() {
        List<VBox> cards=Arrays.asList(salesCard,transactionsCard,medicinesCard,lowStockCard,
                expiryCard,patientsCard,unitsCard,profitCard,uncostedCard);
        int index=0;
        for(VBox card:cards) {
            if(card==null)continue;
            card.setOpacity(0);
            card.setTranslateY(14);
            PauseTransition delay=new PauseTransition(Duration.millis(index*65));
            delay.setOnFinished(event->{
                FadeTransition fade=new FadeTransition(Duration.millis(420),card);
                fade.setFromValue(0);fade.setToValue(1);fade.setInterpolator(Interpolator.EASE_OUT);
                TranslateTransition slide=new TranslateTransition(Duration.millis(420),card);
                slide.setFromY(14);slide.setToY(0);slide.setInterpolator(Interpolator.EASE_OUT);
                new ParallelTransition(fade,slide).play();
            });
            delay.play();
            addCardHoverTransition(card);
            index++;
        }
    }

    private void addCardHoverTransition(VBox card) {
        DropShadow resting=card.getEffect() instanceof DropShadow?(DropShadow)card.getEffect():new DropShadow(12,Color.rgb(24,49,83,0.08));
        card.setOnMouseEntered(event->{
            card.setEffect(new DropShadow(22,Color.rgb(23,59,112,0.18)));
            ScaleTransition scale=new ScaleTransition(Duration.millis(150),card);
            scale.setToX(1.015);scale.setToY(1.015);scale.setInterpolator(Interpolator.EASE_OUT);
            TranslateTransition lift=new TranslateTransition(Duration.millis(150),card);
            lift.setToY(-3);lift.setInterpolator(Interpolator.EASE_OUT);
            new ParallelTransition(scale,lift).play();
        });
        card.setOnMouseExited(event->{
            ScaleTransition scale=new ScaleTransition(Duration.millis(180),card);
            scale.setToX(1);scale.setToY(1);scale.setInterpolator(Interpolator.EASE_BOTH);
            TranslateTransition settle=new TranslateTransition(Duration.millis(180),card);
            settle.setToY(0);settle.setInterpolator(Interpolator.EASE_BOTH);
            new ParallelTransition(scale,settle).play();
            card.setEffect(resting);
        });
    }

    private void refresh() {
        DominoLoading.run(salesTodayLabel, "Loading dashboard overview...",
                OverviewService::load, this::applySnapshot, error -> {
                    AppLogger.error("Refresh dashboard overview", error);
                    if (salesTodayLabel != null) salesTodayLabel.setText("Unavailable");
                });
    }

    private void applySnapshot(OverviewService.Snapshot data) {
        salesTodayLabel.setText(data.salesToday());
        transactionsLabel.setText(data.transactionsToday());
        medicineCountLabel.setText(data.medicineCount());
        lowStockLabel.setText(data.lowStockCount());
        expiryLabel.setText(data.expiryCount());
        patientsLabel.setText(data.patientCount());
        unitsLabel.setText(data.stockUnits());
        profitTodayLabel.setText(data.grossProfitToday());
        uncostedTodayLabel.setText(data.uncostedToday());
        recentSalesList.setItems(FXCollections.observableArrayList(data.recentSales()));
        topMedicinesList.setItems(FXCollections.observableArrayList(data.topMedicines()));
        expiryAlertsList.setItems(FXCollections.observableArrayList(data.expiryAlerts()));
        renderSalesTrend(data.salesTrend());
        renderCategoryChart(data.categories());
    }

    private void renderSalesTrend(Map<LocalDate,Double> totals) {
        XYChart.Series<String,Number> series=new XYChart.Series<>();
        series.setName("Sales");
        for(int i=6;i>=0;i--) {
            LocalDate day=LocalDate.now().minusDays(i);
            series.getData().add(new XYChart.Data<>(day.format(DateTimeFormatter.ofPattern("EEE")),totals.getOrDefault(day,0.0)));
        }
        salesTrendChart.getData().setAll(series);
    }

    private void renderCategoryChart(List<OverviewService.CategoryStock> categories) {
        List<PieChart.Data> data=new ArrayList<>();
        Map<String,String> colors=new HashMap<>();
        for(OverviewService.CategoryStock item:categories) {
            data.add(new PieChart.Data(item.category()+" ("+item.units()+")",item.units()));
            int index=Math.floorMod(item.category().toLowerCase(Locale.ROOT).hashCode(),CATEGORY_COLORS.length);
            colors.put(item.category(),CATEGORY_COLORS[index]);
        }
        categoryChart.setAnimated(true);
        categoryChart.setLegendVisible(false);
        categoryChart.setLabelsVisible(false);
        categoryChart.getData().clear();
        categoryLegend.getChildren().clear();
        categoryChart.setData(FXCollections.observableArrayList(data));
        for(PieChart.Data slice:data) {
            String category=slice.getName().replaceFirst(" \\(\\d+\\)$","");
            String color=colors.getOrDefault(category,CATEGORY_COLORS[0]);
            if(slice.getNode()!=null)slice.getNode().setStyle("-fx-pie-color: "+color+";");
            Circle marker=new Circle(5,Color.web(color));
            Label label=new Label(slice.getName());
            label.setWrapText(false);
            label.setMinWidth(Label.USE_PREF_SIZE);
            label.setStyle("-fx-font-size:11px;-fx-text-fill:#334155;");
            HBox item=new HBox(6,marker,label);
            item.setAlignment(Pos.CENTER_LEFT);
            item.setMinWidth(HBox.USE_PREF_SIZE);
            item.setPrefWidth(HBox.USE_COMPUTED_SIZE);
            categoryLegend.getChildren().add(item);
        }
        categoryLegend.setMinWidth(HBox.USE_PREF_SIZE);
        categoryLegend.setPrefWidth(HBox.USE_COMPUTED_SIZE);
    }
}
