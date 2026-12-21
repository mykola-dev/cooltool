package ds.cooltool

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import ds.cooltool.metrics.Problem
import ds.cooltool.metrics.ProblemKind

/** [this] in the app's language; nested problems are rendered the same way. */
fun Problem.text(resources: Resources): String =
    resources.getString(kind.res, *args.map { if (it is Problem) it.text(resources) else it.toString() }.toTypedArray())

@Composable
fun Problem.text(): String {
    LocalConfiguration.current
    return text(LocalContext.current.resources)
}

/** Generated from [ProblemKind] with `problems.xml`; every kind has a resource. */
@get:StringRes
val ProblemKind.res: Int get() = when (this) {
    ProblemKind.Invalid -> R.string.problem_invalid
    ProblemKind.EnterCharacters -> R.string.problem_enter_characters
    ProblemKind.UpToCharacters -> R.string.problem_up_to_characters
    ProblemKind.NoControlCharacters -> R.string.problem_no_control_characters
    ProblemKind.NumberRange -> R.string.problem_number_range
    ProblemKind.EnterBothNumbers -> R.string.problem_enter_both_numbers
    ProblemKind.MinimumBelowMaximum -> R.string.problem_minimum_below_maximum
    ProblemKind.EnterText -> R.string.problem_enter_text
    ProblemKind.EnterShortLabel -> R.string.problem_enter_short_label
    ProblemKind.EnterOutput -> R.string.problem_enter_output
    ProblemKind.FixStep -> R.string.problem_fix_step
    ProblemKind.CommandLimits -> R.string.problem_command_limits
    ProblemKind.NotHomeAssistantEntity -> R.string.problem_not_home_assistant_entity
    ProblemKind.TemplateLimits -> R.string.problem_template_limits
    ProblemKind.UnknownPlaceholder -> R.string.problem_unknown_placeholder
    ProblemKind.OneIcon -> R.string.problem_one_icon
    ProblemKind.DerivedReadsBuiltIn -> R.string.problem_derived_reads_built_in
    ProblemKind.TooManySteps -> R.string.problem_too_many_steps
    ProblemKind.UnsupportedRecipe -> R.string.problem_unsupported_recipe
    ProblemKind.PatternLength -> R.string.problem_pattern_length
    ProblemKind.TextHasNoFormula -> R.string.problem_text_has_no_formula
    ProblemKind.OnOffNeedsBothTexts -> R.string.problem_on_off_needs_both_texts
    ProblemKind.OnOffIsPlainNumber -> R.string.problem_on_off_is_plain_number
    ProblemKind.UnsupportedBinding -> R.string.problem_unsupported_binding
    ProblemKind.InvalidPattern -> R.string.problem_invalid_pattern
    ProblemKind.PatternTooComplex -> R.string.problem_pattern_too_complex
    ProblemKind.InStep -> R.string.problem_in_step
    ProblemKind.DoubledBackslash -> R.string.problem_doubled_backslash
    ProblemKind.DanglingDollar -> R.string.problem_dangling_dollar
    ProblemKind.ExpectedGroupNumber -> R.string.problem_expected_group_number
    ProblemKind.NoSuchGroup -> R.string.problem_no_such_group
    ProblemKind.UnclosedGroup -> R.string.problem_unclosed_group
    ProblemKind.GroupNotParticipating -> R.string.problem_group_not_participating
    ProblemKind.OutputTooLong -> R.string.problem_output_too_long
    ProblemKind.SourceTooLarge -> R.string.problem_source_too_large
    ProblemKind.NoMatch -> R.string.problem_no_match
    ProblemKind.EmptyMatch -> R.string.problem_empty_match
    ProblemKind.EmptyResult -> R.string.problem_empty_result
    ProblemKind.NotOnOrOff -> R.string.problem_not_on_or_off
    ProblemKind.NotSingleLine -> R.string.problem_not_single_line
    ProblemKind.NotUtf8 -> R.string.problem_not_utf8
    ProblemKind.UnsupportedResult -> R.string.problem_unsupported_result
    ProblemKind.NonFiniteValue -> R.string.problem_non_finite_value
    ProblemKind.SourceNoReading -> R.string.problem_source_no_reading
    ProblemKind.NonFiniteInput -> R.string.problem_non_finite_input
    ProblemKind.DivisionByZero -> R.string.problem_division_by_zero
    ProblemKind.ArithmeticOverflow -> R.string.problem_arithmetic_overflow
    ProblemKind.ArithmeticUnderflow -> R.string.problem_arithmetic_underflow
    ProblemKind.FormulaTooLong -> R.string.problem_formula_too_long
    ProblemKind.FormulaTooDeep -> R.string.problem_formula_too_deep
    ProblemKind.MissingParenthesis -> R.string.problem_missing_parenthesis
    ProblemKind.NotADecimal -> R.string.problem_not_a_decimal
    ProblemKind.NonFiniteDecimal -> R.string.problem_non_finite_decimal
    ProblemKind.DecimalUnderflow -> R.string.problem_decimal_underflow
    ProblemKind.UnexpectedFormulaToken -> R.string.problem_unexpected_formula_token
    ProblemKind.ProfileTooLarge -> R.string.problem_profile_too_large
    ProblemKind.NotProfile -> R.string.problem_not_profile
    ProblemKind.BackupTooLarge -> R.string.problem_backup_too_large
    ProblemKind.UnsupportedProfileVersion -> R.string.problem_unsupported_profile_version
    ProblemKind.ProfileStringTooLong -> R.string.problem_profile_string_too_long
    ProblemKind.DuplicateProfileField -> R.string.problem_duplicate_profile_field
    ProblemKind.ProfileTooDeep -> R.string.problem_profile_too_deep
    ProblemKind.ProfilesUnchanged -> R.string.problem_profiles_unchanged
    ProblemKind.DocumentUnreadable -> R.string.problem_document_unreadable
    ProblemKind.DocumentAccessDenied -> R.string.problem_document_access_denied
    ProblemKind.InvalidProfile -> R.string.problem_invalid_profile
    ProblemKind.InvalidProfileFields -> R.string.problem_invalid_profile_fields
    ProblemKind.MissingProfileFields -> R.string.problem_missing_profile_fields
    ProblemKind.PickerUnavailable -> R.string.problem_picker_unavailable
    ProblemKind.ProfilesNotLoaded -> R.string.problem_profiles_not_loaded
    ProblemKind.ProfileTooLargeToExport -> R.string.problem_profile_too_large_to_export
    ProblemKind.ExportInterrupted -> R.string.problem_export_interrupted
    ProblemKind.ExportIncomplete -> R.string.problem_export_incomplete
    ProblemKind.ExportDenied -> R.string.problem_export_denied
    ProblemKind.ProfilesNotSaved -> R.string.problem_profiles_not_saved
    ProblemKind.InvalidProfileName -> R.string.problem_invalid_profile_name
    ProblemKind.ProfileGone -> R.string.problem_profile_gone
    ProblemKind.AudioPermissionRequired -> R.string.problem_audio_permission_required
    ProblemKind.AudioVisualizationUnsupported -> R.string.problem_audio_visualization_unsupported
    ProblemKind.AudioCaptureUnavailable -> R.string.problem_audio_capture_unavailable
    ProblemKind.AudioConfigurationUnsupported -> R.string.problem_audio_configuration_unsupported
    ProblemKind.AudioCaptureFailed -> R.string.problem_audio_capture_failed
    ProblemKind.MicrophoneSilenced -> R.string.problem_microphone_silenced
    ProblemKind.PlaybackCaptureFailed -> R.string.problem_playback_capture_failed
    ProblemKind.PlaybackConsentExpired -> R.string.problem_playback_consent_expired
    ProblemKind.AudioServiceFailed -> R.string.problem_audio_service_failed
    ProblemKind.PlaybackAltNeedsAndroid10 -> R.string.problem_playback_alt_needs_android10
    ProblemKind.PlaybackConsentRequired -> R.string.problem_playback_consent_required
    ProblemKind.MicrophoneRetry -> R.string.problem_microphone_retry
    ProblemKind.AudioServiceRetry -> R.string.problem_audio_service_retry
    ProblemKind.AudioNeedsPanel -> R.string.problem_audio_needs_panel
    ProblemKind.NotWebAddress -> R.string.problem_not_web_address
    ProblemKind.StartWithHttp -> R.string.problem_start_with_http
    ProblemKind.EnterHostName -> R.string.problem_enter_host_name
    ProblemKind.EnterWebAddress -> R.string.problem_enter_web_address
    ProblemKind.ResponseTooLarge -> R.string.problem_response_too_large
    ProblemKind.TimedOut -> R.string.problem_timed_out
    ProblemKind.HttpStatus -> R.string.problem_http_status
    ProblemKind.TooManyRedirects -> R.string.problem_too_many_redirects
    ProblemKind.NoNetworkConnection -> R.string.problem_no_network_connection
    ProblemKind.HostNotFound -> R.string.problem_host_not_found
    ProblemKind.ConnectionFailed -> R.string.problem_connection_failed
    ProblemKind.SecureConnectionFailed -> R.string.problem_secure_connection_failed
    ProblemKind.NetworkError -> R.string.problem_network_error
    ProblemKind.NotEntityId -> R.string.problem_not_entity_id
    ProblemKind.NotStateList -> R.string.problem_not_state_list
    ProblemKind.NotEntity -> R.string.problem_not_entity
    ProblemKind.EntityUnavailable -> R.string.problem_entity_unavailable
    ProblemKind.StateUnknown -> R.string.problem_state_unknown
    ProblemKind.NoSuchAttribute -> R.string.problem_no_such_attribute
    ProblemKind.AttributeEmpty -> R.string.problem_attribute_empty
    ProblemKind.EnterServerAddress -> R.string.problem_enter_server_address
    ProblemKind.AddressWithoutUser -> R.string.problem_address_without_user
    ProblemKind.AddressWithoutQuery -> R.string.problem_address_without_query
    ProblemKind.PasteToken -> R.string.problem_paste_token
    ProblemKind.NotToken -> R.string.problem_not_token
    ProblemKind.HomeAssistantNotSetUp -> R.string.problem_home_assistant_not_set_up
    ProblemKind.TokenRejected -> R.string.problem_token_rejected
    ProblemKind.NotFoundOnServer -> R.string.problem_not_found_on_server
    ProblemKind.ChooseEntity -> R.string.problem_choose_entity
    ProblemKind.SourceUnbound -> R.string.problem_source_unbound
    ProblemKind.ReaderUnavailable -> R.string.problem_reader_unavailable
    ProblemKind.SourceTimedOut -> R.string.problem_source_timed_out
    ProblemKind.SourceFailed -> R.string.problem_source_failed
    ProblemKind.SourceSensorOff -> R.string.problem_source_sensor_off
    ProblemKind.RecipeMissing -> R.string.problem_recipe_missing
    ProblemKind.RecipeValid -> R.string.problem_recipe_valid
    ProblemKind.DerivedByMonitor -> R.string.problem_derived_by_monitor
    ProblemKind.ProcessByShellLink -> R.string.problem_process_by_shell_link
    ProblemKind.NetworkByApp -> R.string.problem_network_by_app
    ProblemKind.ChooseProgram -> R.string.problem_choose_program
    ProblemKind.ShellLinkUnavailable -> R.string.problem_shell_link_unavailable
    ProblemKind.ShellLinkFailed -> R.string.problem_shell_link_failed
    ProblemKind.ShellLinkTimedOut -> R.string.problem_shell_link_timed_out
    ProblemKind.ShellLinkReadFailed -> R.string.problem_shell_link_read_failed
    ProblemKind.WorkerDeadline -> R.string.problem_worker_deadline
    ProblemKind.WorkerResponse -> R.string.problem_worker_response
    ProblemKind.WorkerConnection -> R.string.problem_worker_connection
    ProblemKind.WorkerStopped -> R.string.problem_worker_stopped
    ProblemKind.WorkerBindingInvalidated -> R.string.problem_worker_binding_invalidated
    ProblemKind.WorkerBindingUnavailable -> R.string.problem_worker_binding_unavailable
    ProblemKind.WorkerNotStarted -> R.string.problem_worker_not_started
    ProblemKind.WorkerDenied -> R.string.problem_worker_denied
    ProblemKind.Cancelled -> R.string.problem_cancelled
    ProblemKind.AccessDenied -> R.string.problem_access_denied
    ProblemKind.ReadFailed -> R.string.problem_read_failed
    ProblemKind.SourceUnreadable -> R.string.problem_source_unreadable
    ProblemKind.NotAllowedAttribute -> R.string.problem_not_allowed_attribute
    ProblemKind.UnsupportedSysfsLayout -> R.string.problem_unsupported_sysfs_layout
    ProblemKind.NotRegularAttribute -> R.string.problem_not_regular_attribute
    ProblemKind.SourceChanged -> R.string.problem_source_changed
    ProblemKind.NoProgress -> R.string.problem_no_progress
    ProblemKind.SelectDocument -> R.string.problem_select_document
    ProblemKind.DocumentDisappeared -> R.string.problem_document_disappeared
    ProblemKind.VirtualDocument -> R.string.problem_virtual_document
    ProblemKind.DocumentMetadata -> R.string.problem_document_metadata
    ProblemKind.DocumentNotOpened -> R.string.problem_document_not_opened
    ProblemKind.NotRegularDocument -> R.string.problem_not_regular_document
}
