package com.labslot.planner;

import java.util.List;

import com.labslot.file.UploadedFile;
import com.labslot.workflow.WorkflowPlan;

public interface WorkflowPlanner {

    WorkflowPlan plan(String prompt, List<UploadedFile> files);
}
