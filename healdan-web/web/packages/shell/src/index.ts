// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

// What every app of the workspace needs that asks the server or draws the frame's shared parts. It registers no router
// and uses no typed Link: each app registers its own router, which one program can't hold twice.

export { ServicesProvider, useApi, useReportSignedOut, useSignedOut } from './services'
export { createSignedOut, type SignedOutState } from './signedOut'
export { ASK_ON_RETURN, createQueryClient, listenForReturn, type QueryClientOptions } from './queryClient'
export type { PageOf } from './pages'
export { preferences, type Preferences } from './preferences'
export { FOLDER_COLUMN_IDS, STANDARD_FOLDER_COLUMNS, folderColumnNames, type FolderColumn } from './lists/folderColumns'
export { createColumnLayouts, type ColumnLayout, type ColumnLayoutOptions, type ColumnLayoutState, type OwnLayout } from './lists/columnLayouts'
export { useShownColumns, useTableChoice, useTableWidths, type TableChoice, type TableWidths } from './lists/useTableColumns'
export { directionOf, shownSort, sortSearch, useBrowserSort, type AddressSort, type BrowserSortOptions } from './lists/browserSort'
export { compareKeys, numberKey, sortByKeys, textKey, textPart, timeKey, type SortKey, type SortKeys, type SortPart } from './lists/sortRows'
export { docReferenceOf, parseSearch, stringifySearch } from './search'
export {
  createFolder,
  fetchSubfolders,
  idFrom,
  shellKeys,
  useCheckouts,
  useDocument,
  useFavorites,
  useFolder,
  useFolderContents,
  useFolderForm,
  useLookup,
  useMe,
  useMyMatters,
  useProperties,
  useRecentClients,
  useRecentDocuments,
  useRecentFolders,
  useRecentMatters,
  useVersions,
} from './queries'
export { useFavorite, type Favorite, type Starred } from './places/favorite'
export { useAddMatterAction, useMyMattersChange, useMyMattersSettled } from './places/myMatters'
export { PlacesNav, type MenuSection, type NavPlace, type PlacesNavBrowse, type PlacesNavProps, type PlacesRows, type RecentOf } from './places/PlacesNav'
export { fieldErrors, isLostRequest, isStorageUnreachable, messageFor } from './frame/errors'
export { FRAME_KEPT, launchDownload } from './download'
export { MessagesProvider, useMessageFor } from './frame/messages'
export { NARROW, focusInto, isInnermost, openLayer, useLayerEsc, useNarrow } from './frame/narrow'
export { SideRegion, SideRegionEmpty, type SideRegionProps } from './frame/SideRegion'
export { MAIN_MIN, RIGHT, rightLimits, useWindowWidth, within, type Limits } from './frame/sideWidths'
export { FiltersBeside, FiltersFunnel, FiltersProvider, useFiltersBeside, type FiltersBesideProps, type FiltersBesideState, type FiltersProviderProps } from './frame/FiltersBeside'
export { Mark } from './frame/Mark'
export { NAVIGATION_BUTTON, TopBar, type BrandLinkProps, type NavigationButton, type TopBarProps } from './frame/TopBar'
export { FrameLayout, type FrameLayoutProps, type FrameRootProps } from './frame/FrameLayout'
export { SignedOut } from './frame/SignedOut'
export { InsecureAddress, pathUnder, secureAddressOf } from './frame/InsecureAddress'
export { NoAdminAccess } from './frame/NoAdminAccess'
export { ErrorPanel } from './frame/ErrorPanel'
export { RouteError } from './frame/RouteError'
export { ruleSentence, useRefusalFor } from './frame/refusals'
export { Refusal, type RefusalProps } from './frame/Refusal'
export { Confirm, type ConfirmProps } from './dialogs/Confirm'
export { SERVER_INFO_WAIT_MS, startApp, type StartOptions } from './start'
export { FIELDS, mismatched, refusalOf, said, type Field, type PasswordRefusal } from './frame/passwordRefusals'
export { goTo } from './frame/navigate'
export { PersonMenu } from './frame/PersonMenu'
export { HelpMenu } from './frame/HelpMenu'
export { inOrder, levelOf, NAMED_LEVELS, PERMISSIONS, permissionsOf, type AccessKind, type Level, type NamedLevel, type Permission } from './access/levels'
export { grantOf, sameGrants, sortGrants, takenBy, type Grant, type ListedRow } from './access/grants'
export { AccessRows, type AccessLimit, type AccessRowsProps } from './access/AccessRows'
export { LevelPicker, levelLabel, type LevelPickerProps } from './access/LevelPicker'
export { AddPersonOrGroup, type AddPersonOrGroupProps, type Found, type Search } from './access/AddPersonOrGroup'
export { TYPED_MAX, TYPING_DELAY_MS, typed, useDebounced } from './access/typing'
export {
  type FieldsPage,
  appliesTo,
  changedValues,
  choicesOf,
  classDraftOf,
  clientLine,
  formClass,
  isEditable,
  isNumber,
  notNumbers,
  numberOk,
  peopleOf,
  personOf,
  propertyDraft,
  propertyValue,
  shownAtOpening,
  shownFields,
  subclassOutside,
  textOf,
} from './properties/propertyValues'
export {
  filterKind,
  isDay,
  isFilterDay,
  isFilterNumber,
  isReversedNumbers,
  LONGEST_TEXT,
  MOST_PROPERTIES,
  numberProblems,
  ungrouped,
  type NumberProblems,
  type PropertyColumn,
  type PropertyFilterValue,
  type PropertyKindOfFilter,
} from './properties/filterValues'
export { PropertyControl, type PropertyControlProps } from './properties/PropertyControl'
export { FieldsForm, type FieldsFormProps } from './properties/FieldsForm'
export { PropertiesForm, type PropertiesFormProps } from './properties/PropertiesForm'
export { UserField, type UserFieldProps } from './properties/UserField'
export { PropertyList, type PropertyRow } from './properties/PropertyList'
export { isEmpty, missingRequired, withUntickedAsNo } from './properties/required'
export { Thumbnail, THUMBNAIL_RETRY_MS } from './details/Thumbnail'
export { DocumentProperties, type DetailsContext } from './details/DocumentProperties'
export { Versions, type VersionsProps } from './details/Versions'
export { groupVersions, isComplete, isSave, majorOf, type VersionGroup } from './details/versionGroups'
