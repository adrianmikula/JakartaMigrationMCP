package adrianmikula.jakartamigration.intellij.ui;

import adrianmikula.jakartamigration.coderefactoring.domain.RecipeExecutionHistory;
import adrianmikula.jakartamigration.coderefactoring.service.RecipeService;
import adrianmikula.jakartamigration.credits.CreditType;
import adrianmikula.jakartamigration.credits.CreditsService;
import adrianmikula.jakartamigration.config.FeatureFlagsProperties;
import adrianmikula.jakartamigration.intellij.license.CheckLicense;
import adrianmikula.jakartamigration.analytics.service.UserIdentificationService;
import adrianmikula.jakartamigration.analytics.service.UsageService;
import adrianmikula.jakartamigration.intellij.ui.UIColors;
import adrianmikula.jakartamigration.intellij.ui.components.TruncationHelper;
import adrianmikula.jakartamigration.intellij.ui.components.TruncationNoticePanel;
import adrianmikula.jakartamigration.intellij.util.NotificationHelper;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.Desktop;
import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Tab component for viewing recipe execution history and performing undos (Premium).
 * Req: History rows are refreshed automatically after a recipe is run from the refactor tab.
 * Req: Action column shows "Apply" for apply actions, not "Undo".
 * Req: Write-safe context used for all UI updates (ApplicationManager.invokeLater).
 */
public class HistoryTabComponent {
    private static final Logger LOG = Logger.getInstance(HistoryTabComponent.class);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final JPanel panel;
    private final Project project;
    private final RecipeService recipeService;
    private final CreditsService creditsService;
    private JBTable historyTable;
    private DefaultTableModel tableModel;
    private JButton undoButton;
    private TruncationNoticePanel truncationNoticePanel;
    private final TruncationHelper truncationHelper;

    // Callback to notify UI to refresh credits display
    private Runnable onCreditUsed;

    public HistoryTabComponent(@NotNull Project project, RecipeService recipeService) {
        this.project = project;
        this.recipeService = recipeService;
        this.creditsService = new CreditsService();
        this.truncationHelper = new TruncationHelper();
        this.panel = new JBPanel<>(new BorderLayout());
        initializeComponent();
    }

    public void setOnCreditUsed(Runnable callback) {
        this.onCreditUsed = callback;
    }

    private void notifyCreditUsed() {
        if (onCreditUsed != null) {
            onCreditUsed.run();
        }
    }

    private void initializeComponent() {
        String[] columnNames = { "ID", "Recipe", "Status", "Date Applied", "Files Changed", "Action" };
        tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        historyTable = new JBTable(tableModel);
        historyTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyTable.getTableHeader().setReorderingAllowed(false);
        
        // Apply custom cell renderer for color coding
        HistoryTableCellRenderer renderer = new HistoryTableCellRenderer();
        for (int i = 0; i < historyTable.getColumnCount(); i++) {
            historyTable.getColumnModel().getColumn(i).setCellRenderer(renderer);
        }

        JBScrollPane scrollPane = new JBScrollPane(historyTable);
        panel.add(scrollPane, BorderLayout.CENTER);

        // Prominent truncation notice for free users
        truncationNoticePanel = new TruncationNoticePanel();
        truncationNoticePanel.setVisible(false);

        JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));

        JButton undoButton = new JButton("↶ Undo Selected");
        undoButton.addActionListener(e -> handleUndo());
        this.undoButton = undoButton;
        actionsPanel.add(undoButton);

        JPanel southPanel = new JBPanel<>(new BorderLayout());
        southPanel.add(truncationNoticePanel, BorderLayout.NORTH);
        southPanel.add(actionsPanel, BorderLayout.SOUTH);
        panel.add(southPanel, BorderLayout.SOUTH);

        // Add selection listener to enable/disable undo button based on selection
        historyTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateUndoButtonState();
            }
        });

        refreshHistory();
    }

    public void refreshHistory() {
        if (recipeService == null) {
            LOG.warn("RecipeService is null, cannot load history");
            return;
        }

        Path projectPath = Paths.get(project.getBasePath());
        List<RecipeExecutionHistory> history = recipeService.getHistory(projectPath);
        LOG.info("Loading " + history.size() + " history records");

        tableModel.setRowCount(0);

        boolean shouldTruncate = truncationHelper.shouldTruncateResults();
        int truncationLimit = shouldTruncate ? truncationHelper.getHistoryTruncationLimit() : Integer.MAX_VALUE;
        int addedCount = 0;

        for (RecipeExecutionHistory h : history) {
            if (addedCount >= truncationLimit) {
                break;
            }
            // Bug fix: Action column shows "Applied" for apply actions, "Undo" for undo actions
            String action;
            if (h.isUndo()) {
                action = "Undo";
            } else if (h.isSuccess()) {
                action = "Applied";
            } else {
                action = "-";
            }

            tableModel.addRow(new Object[] {
                    h.getId(),
                    h.getRecipeName(),
                    h.isSuccess() ? (h.isUndo() ? "Undone" : "Success") : "Failed",
                    DATE_FORMATTER.format(h.getExecutedAt()),
                    h.getAffectedFiles().size(),
                    action
            });
            addedCount++;
        }

        // Show prominent upsell notice when history is truncated for free users
        if (shouldTruncate && history.size() > truncationLimit) {
            truncationNoticePanel.updateMessage(truncationLimit, history.size(), "history records");
        } else {
            truncationNoticePanel.setVisible(false);
        }

        updateUndoButtonState();
    }

    /**
     * Updates the enabled state of the undo button based on the current selection.
     * Undo button should be disabled when:
     * - No row is selected
     * - Selected row is a failed execution
     * - Selected row is already an undo action
     * - Selected recipe is archived (can no longer be undone)
     * Undo button should be enabled when:
     * - Selected row is a successful "Applied" action with non-archived recipe
     */
    private void updateUndoButtonState() {
        int selectedRow = historyTable.getSelectedRow();
        boolean canUndo = false;
        String disabledReason = null;

        if (selectedRow != -1 && tableModel.getRowCount() > 0) {
            String status = (String) tableModel.getValueAt(selectedRow, 2);
            String action = (String) tableModel.getValueAt(selectedRow, 5);
            String recipeName = (String) tableModel.getValueAt(selectedRow, 1);

            // Check if this is a successful "Applied" action
            boolean isSuccessApplied = "Success".equals(status) && "Applied".equals(action);

            if (isSuccessApplied) {
                // Check if recipe is archived (historical recipes can't be undone)
                boolean isArchived = recipeService.isRecipeArchived(recipeName);
                if (isArchived) {
                    canUndo = false;
                    disabledReason = "This recipe has been archived and can no longer be undone";
                } else {
                    canUndo = true;
                }
            }
        }

        undoButton.setEnabled(canUndo);
        undoButton.setToolTipText(disabledReason != null ? disabledReason :
                canUndo ? "Undo this recipe execution" : null);
    }

    private void handleUndo() {
        int selectedRow = historyTable.getSelectedRow();
        if (selectedRow == -1) {
            // Use ApplicationManager.invokeLater for write-safe context
            ApplicationManager.getApplication().invokeLater(() ->
                NotificationHelper.showWarning(project, "No Selection", "Please select an execution to undo."));
            return;
        }

        Long executionId = (Long) tableModel.getValueAt(selectedRow, 0);
        String recipeName = (String) tableModel.getValueAt(selectedRow, 1);
        String status = (String) tableModel.getValueAt(selectedRow, 2);

        if ("Undone".equals(status)) {
            ApplicationManager.getApplication().invokeLater(() ->
                NotificationHelper.showError(project, "Already Undone", "This action has already been undone."));
            return;
        }

        if ("Failed".equals(status)) {
            ApplicationManager.getApplication().invokeLater(() ->
                NotificationHelper.showError(project, "Cannot Undo", "Cannot undo a failed execution."));
            return;
        }

        // Check credits for free users (undo consumes 1 action credit)
        boolean isPremium = CheckLicense.isLicensed() != null && CheckLicense.isLicensed();
        if (!isPremium) {
            if (!creditsService.hasCredits(CreditType.ACTIONS)) {
                int result = Messages.showYesNoDialog(project,
                        "You've used all your action credits.\n\n" +
                        "Undo operations require credits. Upgrade to Premium for unlimited undo.",
                        "Credits Exhausted",
                        "Upgrade to Premium",
                        "Cancel",
                        Messages.getWarningIcon());
                if (result == Messages.YES) {
                    // Track upgrade click before opening marketplace
                    try {
                        UserIdentificationService userIdentificationService = new UserIdentificationService();
                        UsageService usageService = new UsageService(userIdentificationService);
                        usageService.trackUpgradeClick("history_credit_exhausted", "History");
                    } catch (Exception e) {
                        // Log error but don't prevent upgrade
                        LOG.warn("Failed to track upgrade click analytics", e);
                    }
                    openMarketplace();
                }
                return;
            }
        }

        int confirm = Messages.showYesNoDialog(project,
                "Undo changes made by '" + recipeName + "' (ID: " + executionId + ")?\n\n" +
                        "This will restore files to their previous state.",
                "Confirm Undo",
                Messages.getQuestionIcon());

        if (confirm == Messages.YES) {
            // Use credit if free tier
            if (!isPremium) {
                boolean creditUsed = creditsService.useCredit(CreditType.ACTIONS, "History", "undo_action");
                if (creditUsed) {
                    LOG.info("Credit deducted for undo in History tab. Remaining: " +
                        creditsService.getRemainingCredits(CreditType.ACTIONS));
                    notifyCreditUsed(); // Refresh UI
                } else {
                    LOG.warn("Failed to deduct credit for undo in History tab");
                }
            }
            LOG.info("Undoing execution: " + executionId);
            Path projectPath = Paths.get(project.getBasePath());

            CompletableFuture.supplyAsync(() -> recipeService.undoRecipe(executionId, projectPath))
                    .thenAccept(result -> {
                        // Use ApplicationManager.invokeLater for write-safe context
                        ApplicationManager.getApplication().invokeLater(() -> {
                            if (result.success()) {
                                Messages.showInfoMessage(project,
                                        "Successfully undone '" + recipeName + "'.\n" +
                                                "Restored " + result.filesChanged() + " files.",
                                        "Undo Successful");
                                refreshHistory();
                            } else {
                                Messages.showErrorDialog(project,
                                        "Failed to undo: " + result.errorMessage(),
                                        "Undo Failed");
                            }
                        });
                    });
        }
    }

    public JPanel getPanel() {
        return panel;
    }

    /**
     * Opens the JetBrains Marketplace for upgrade.
     */
    private void openMarketplace() {
        String marketplaceUrl = FeatureFlagsProperties.getMarketplaceUrl();
        try {
            Desktop.getDesktop().browse(new URI(marketplaceUrl));
        } catch (Exception ex) {
            LOG.warn("Failed to open marketplace URL", ex);
            Messages.showInfoMessage(
                project,
                "Please visit: " + marketplaceUrl,
                "Upgrade to Premium"
            );
        }
    }
}

/**
 * Custom cell renderer for the history table to add color coding:
 * - Green for successful actions
 * - Red for failed actions  
 * - Yellow for undo actions
 */
class HistoryTableCellRenderer extends DefaultTableCellRenderer {
    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
        Component component = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
        
        if (!isSelected) {
            // Get the status from column 2 (Status column)
            String status = (String) table.getValueAt(row, 2);
            String action = (String) table.getValueAt(row, 5); // Action column
            
            if ("Failed".equals(status)) {
                // Red for failed actions
                component.setForeground(new Color(220, 53, 69)); // Bootstrap danger red
                component.setBackground(new Color(248, 215, 218)); // Light red background
            } else if ("Undo".equals(action)) {
                // Yellow for undo actions
                component.setForeground(new Color(255, 193, 7)); // Bootstrap warning yellow
                component.setBackground(new Color(255, 248, 225)); // Light yellow background
            } else if ("Success".equals(status)) {
                // Green for successful actions
                component.setForeground(new Color(25, 135, 84)); // Bootstrap success green
                component.setBackground(new Color(223, 240, 216)); // Light green background
            } else if ("Undone".equals(status)) {
                // Light gray for undone actions
                component.setForeground(new Color(108, 117, 125)); // Gray
                component.setBackground(UIColors.PANEL_BACKGROUND); // Light gray background
            } else {
                // Default colors
                component.setForeground(table.getForeground());
                component.setBackground(table.getBackground());
            }
        }
        
        return component;
    }
}
