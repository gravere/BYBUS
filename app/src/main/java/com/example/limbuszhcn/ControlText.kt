package com.example.limbuszhcn

import android.animation.ValueAnimator
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Keep the entire accessibility label. Only an overflowing control moves;
 * prose, form input and warning text remain selectable and may wrap. */
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun ControlText(
    text:String,modifier:Modifier=Modifier,color:Color=Color.Unspecified,
    style:TextStyle=LocalTextStyle.current,fontWeight:FontWeight?=null,textAlign:TextAlign?=null
) {
    val line=text.replace('\n',' ').replace('\r',' ')
    val travel=if(ValueAnimator.areAnimatorsEnabled())
        Modifier.basicMarquee(iterations=Int.MAX_VALUE,initialDelayMillis=1750,
            velocity=36.dp,spacing=MarqueeSpacing(30.dp))
    else Modifier.horizontalScroll(rememberScrollState())
    Text(line,modifier.guideTarget(line).then(travel),color=color,style=style,fontWeight=fontWeight,textAlign=textAlign,
        maxLines=1,softWrap=false)
}
