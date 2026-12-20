package com.example.videoeditor.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.videoeditor.core.task.ProcessingCoordinator
import com.example.videoeditor.feature.extract.ExtractScreen
import com.example.videoeditor.feature.extract.ExtractViewModel
import com.example.videoeditor.feature.home.HomeScreen
import com.example.videoeditor.feature.merge.MergeScreen
import com.example.videoeditor.feature.merge.MergeViewModel
import com.example.videoeditor.feature.reverse.ReverseScreen
import com.example.videoeditor.feature.reverse.ReverseViewModel

object Routes {
    const val HOME = "home"
    const val REVERSE = "reverse"
    const val MERGE = "merge"
    const val EXTRACT = "extract"
}

@Composable
fun AppNavHost(coordinator: ProcessingCoordinator) {
    val navController = rememberNavController()
    val activeTask by coordinator.activeTask.collectAsStateWithLifecycle()

    NavHost(
        navController = navController,
        startDestination = Routes.HOME
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                activeTask = activeTask,
                onOpenFeature = { route ->
                    navController.navigate(route) { launchSingleTop = true }
                },
                onCancelTask = { coordinator.cancelActive() }
            )
        }
        composable(Routes.REVERSE) {
            val viewModel: ReverseViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { ReverseViewModel(coordinator) }
                }
            )
            ReverseScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.MERGE) {
            val viewModel: MergeViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { MergeViewModel(coordinator) }
                }
            )
            MergeScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.EXTRACT) {
            val viewModel: ExtractViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { ExtractViewModel(coordinator) }
                }
            )
            ExtractScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
