package edu.bu.seatscout

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource

internal data class LibraryPhoto(
    @param:DrawableRes val resource: Int,
    val description: String,
    val credit: String,
    val source: String,
    val campusCaption: String? = null
)

internal val CampusPhoto = LibraryPhoto(
    R.drawable.campus_data_sciences, "BU Center for Computing and Data Sciences from Commonwealth Avenue",
    "4300streetcar · CC BY 4.0",
    "https://commons.wikimedia.org/wiki/File:Boston_University_Center_for_Computing_and_Data_Sciences_June_2025_1.jpg"
)

@Composable
internal fun BuildingPhoto(photo: LibraryPhoto, modifier: Modifier, description: String? = photo.description) {
    Image(painterResource(photo.resource), description, modifier, contentScale = ContentScale.Crop)
}

private val FenwayPhoto = LibraryPhoto(
    R.drawable.campus_fenway, "Wheelock College grounds on BU’s Fenway Campus",
    "Daderot · Public domain",
    "https://commons.wikimedia.org/wiki/File:Campus_view_-_Wheelock_College_-_DSC09867.JPG",
    "Fenway Campus photo"
)

internal fun libraryPhoto(area: StudyArea): LibraryPhoto = when (area.building) {
    "Duan Family Center for Computing & Data Sciences" -> CampusPhoto
    "Mugar Memorial Library" -> LibraryPhoto(
        R.drawable.library_mugar, "Mugar Memorial Library from Commonwealth Avenue",
        "Pi.1415926535 · CC BY-SA 4.0",
        "https://commons.wikimedia.org/wiki/File:Mugar_Memorial_Library_from_Commonwealth_Avenue,_July_2021.jpg"
    )
    "Frederick S. Pardee Management Library" -> LibraryPhoto(
        R.drawable.library_pardee, "Questrom School of Business, home to Pardee Management Library",
        "Fletcher6 · CC BY-SA 3.0",
        "https://commons.wikimedia.org/wiki/File:BU_School_of_Management.JPG"
    )
    "Stone Science Library" -> LibraryPhoto(
        R.drawable.library_stone, "Stone Science Building in 1948",
        "1948 photo · Boston City Archives · CC BY 2.0",
        "https://commons.wikimedia.org/wiki/File:Commonwealth_Avenue_and_Granby_Street_(2),_October_1948.jpg"
    )
    "Science & Engineering Library" -> LibraryPhoto(
        R.drawable.library_science, "Science & Engineering Library building from the south",
        "Pi.1415926535 · CC BY-SA 4.0",
        "https://commons.wikimedia.org/wiki/File:Boston_University_Life_Science_and_Engineering_Building_from_Worcester_Line_train,_September_2025.jpg"
    )
    "Pickering Educational Resources Library" -> LibraryPhoto(
        R.drawable.library_pickering, "Boston University School of Education building",
        "John Phelan · CC BY 3.0",
        "https://commons.wikimedia.org/wiki/File:Boston_University_School_of_Education,_Boston_MA.jpg"
    )
    "College of Arts & Sciences", "Michael D. Papagiannis Astronomy Library" -> LibraryPhoto(
        R.drawable.library_astronomy, "Boston University College of Arts and Sciences building",
        "Fletcher6 · CC BY-SA 3.0",
        "https://commons.wikimedia.org/wiki/File:Boston_University_College_of_Arts_and_Sciences.jpg"
    )
    "Alumni Medical Library" -> LibraryPhoto(
        R.drawable.library_medical, "Boston University School of Medicine Instructional Building",
        "John Phelan · CC BY 3.0",
        "https://commons.wikimedia.org/wiki/File:Instructional_Building,_BU_School_of_Medicine,_Boston_MA.jpg"
    )
    "College of Communication" -> LibraryPhoto(
        R.drawable.library_communication, "Boston University College of Communication exterior and sign",
        "Gakattack · CC BY-SA 4.0",
        "https://commons.wikimedia.org/wiki/File:210907_COM_Lawn_summer_sign.jpg"
    )
    "College of General Studies" -> LibraryPhoto(
        R.drawable.library_general_studies, "Boston University College of General Studies exterior",
        "Beyond My Ken · CC BY-SA 4.0",
        "https://commons.wikimedia.org/wiki/File:Boston_University,_College_of_General_Studies,_871_Commonwealth_Avenue.jpg"
    )
    "George Sherman Union" -> LibraryPhoto(
        R.drawable.library_gsu, "George Sherman Union exterior",
        "Fletcher6 · CC BY-SA 3.0",
        "https://commons.wikimedia.org/wiki/File:George_Sherman_Union.JPG"
    )
    "Longwood House" -> LibraryPhoto(
        R.drawable.library_longwood, "Longwood House on BU’s Fenway Campus",
        "Daderot · Public domain",
        "https://commons.wikimedia.org/wiki/File:Longwood_House_-_Wheelock_College_-_DSC09877.JPG"
    )
    "Riverway House" -> LibraryPhoto(
        R.drawable.library_riverway, "Riverway House on BU’s Fenway Campus",
        "Daderot · Public domain",
        "https://commons.wikimedia.org/wiki/File:Riverway_House_-_Wheelock_College_-_DSC09878.JPG"
    )
    else -> if (area.campus == "Fenway") FenwayPhoto else CampusPhoto.copy(campusCaption = "BU campus photo")
}
